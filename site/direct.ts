import type { SocketEvent, PageRuntime } from "@moksha/page";
import { viewer } from "./identity.ts";
import { denies, holdsAny } from "./evidence.ts";
import { askedAt, person } from "./media.ts";
import { setMessages } from "./self.ts";
import { accept, hasMore, info, knows, type Row } from "./store.ts";
import { id, list, media, number, outside, readJson, slim, text, type Json } from "./values.ts";

/*
 * Chats, held here for as long as the document lasts. Answers bring a chat and its latest messages, and the socket
 * then brings every change. The latest messages of a chat, and any older one that changed, are published whole under
 * `chat:<key>` on the `live` feed. Older pages go through the ordinary list of the same name.
 */

/** A person, handle and messaging address must agree before the feed can merge duplicate keys. */
export function chatRecipients(users: Json[]): Row[] {
  type Recipient = Row & { data: Json };
  const rows: Recipient[] = [];
  const seen = new Set<string>();
  const counts = new Map<string, number>();
  const labels = (row: Recipient) => [`id:${row.key}`, `handle:${row.data.handle.toLowerCase()}`, `address:${row.data.fbid}`];
  for (const user of users) {
    if (user.is_meta_ai_bot || [user.pk, user.id, user.interop_messaging_user_fbid].some(
      value => typeof value === "number" && !Number.isSafeInteger(value))) continue;
    const who = person(user);
    const fbid = id(user.interop_messaging_user_fbid);
    if (!who || !fbid || !/^[\w.]{1,30}$/.test(who.handle ?? "")) continue;
    // Count each distinct triple once. A conflicting triple still disqualifies every shared field.
    const identity = `${who.id}:${who.handle}:${fbid}`;
    if (seen.has(identity)) continue;
    seen.add(identity);
    const row = { key: who.id, kind: "person", data: { ...who, fbid } };
    rows.push(row);
    for (const label of labels(row)) counts.set(label, (counts.get(label) ?? 0) + 1);
  }
  return rows.filter(row => labels(row).every(label => counts.get(label) === 1));
}

export interface Message {
  id: string;
  at: number;
  mine: boolean;
  /** Words the website shows in the message's row, to find the row again. Empty when they are not known. */
  face: string;
  /** Instagram's own line, such as "You pinned a message". It has no buttons. */
  system: boolean;
  row: Json;
}

export interface Chat {
  /** The number in the chat's address. */
  key: string;
  /** The viewer's own number inside Direct, which is not the account's. */
  me: string;
  folder: "inbox" | "asks" | "hidden";
  head: Json;
  /** When the viewer last read it. */
  read: number;
  marked: boolean;
  last: { at: number; id: string; mine: boolean; text: string; revised?: boolean };
  seen: Map<string, number>;
  messages: Map<string, Message>;
  live: Set<string>;
}

const LIVE_MAX = 100;
const chats = new Map<string, Chat>();
/** Instagram calls the same chat by four numbers. */
const names = new Map<string, string>();
/** What people are called in the chats whose nicknames were asked for. */
const calls = new Map<string, { setting: string; people: Json[] }>();
/** The words that the translation of each message is of, since its writer may change them. */
const foreign = new Map<string, string>();
export const translated = (message: Message) => foreign.get(message.id) === message.face;
export const outdated = (message: Message) => foreign.has(message.id) && !translated(message);
let notes: Json[] = [];
let page: PageRuntime | null = null;

export const chatOf = (name: unknown): Chat | undefined => chats.get(names.get(text(name, 60)) ?? "");
/** Every other chat known here. */
export const others = (chat: Chat) => [...chats.values()].filter(other => other !== chat);
export const ordered = (chat: Chat) => [...chat.messages.values()].sort((a, b) => a.at - b.at);

const nodes = (connection: Json) => list(connection?.edges).map(edge => edge.node).filter(Boolean) as Json[];

function publish(key: string, rows: { key: string; value: Json }[]) {
  page?.feed("live", key).publish(rows, { complete: true, replace: true });
}

/** Whether the list of chats was read here, and nothing was missed since. */
let listed = false;
/** What came that can't be put into a chat yet, because nothing here knew the chat or the message had no time: who wrote, the time on the newest of it, which messages had no time, whether there were more of those than are kept, and when the last of it arrived here. */
interface Stranger { by: Set<string>; at: number; bare: Set<string>; more: boolean; came: number }
const strangers = new Map<string, Stranger>();
const STRANGERS_MAX = 500;
/** More unknown chats wrote than are kept apart. */
let crowded = 0;
/** When the line for messages was last back after a break. */
let missed = 0;
/** When the newest whole list was asked for. */
let whole = 0;
/** The number that messages have for the reader. It is only known once a chat was read. */
const self = () => [...chats.values()].find(one => one.me)?.me ?? "";

/** Whether the chat holds this very message, with its time. */
const holds = (chat: Chat, message: string) => !!message && chat.last.at > 0 && (chat.last.id === message || chat.messages.has(message));

/** Whether the chat was read since, with all that came for it. A message without a time can't be compared, so it has to be there itself. */
const met = (name: string, one: Stranger) => {
  const chat = chatOf(name);
  return !!chat && !one.more && chat.last.at >= one.at && [...one.bare].every(message => holds(chat, message));
};

/** Keeps a message that no chat can take yet. True when it is the first one for that chat. */
function arrived(name: string, source: Json) {
  const known = strangers.get(name);
  const at = number(source.timestamp_ms);
  const message = text(source.message_id, 200);
  const one = known ?? { by: new Set<string>(), at: 0, bare: new Set<string>(), more: false, came: 0 };
  one.came = Date.now();
  if (one.by.size < 20) one.by.add(text(source.sender_fbid, 40));
  if (at > 0) one.at = Math.max(one.at, at);
  else if (message && one.bare.size < 20) one.bare.add(message);
  // Those past the first few aren't kept by name, so only a newer list settles them.
  else one.more = true;
  if (known || strangers.size < STRANGERS_MAX) strangers.set(name, one);
  else crowded = Date.now();
  return !known;
}

/** How many unknown chats hold something from somebody else, and in how many that can't be told yet. */
function unmet() {
  const me = self();
  let theirs = 0;
  let unsure = crowded ? 1 : 0;
  for (const [name, one] of strangers) {
    if (met(name, one)) { strangers.delete(name); continue; }
    // A chat that is known to be unread counts already, and one that is muted or a request never does.
    const chat = chatOf(name);
    if (chat && (chat.folder !== "inbox" || chat.head.muted || chat.last.at > 0 && unread(chat))) continue;
    const { by } = one;
    const others = [...by].filter(who => who !== me);
    if (!others.length) continue;
    // With an unknown reader, two who wrote can't both be the reader.
    if (me ? others.some(Boolean) : by.size > 1 && !by.has("")) theirs++;
    else unsure++;
  }
  return { theirs, unsure };
}

/**
 * The whole list of chats was read by a question sent at [sent]. It says nothing about what arrived here after that, so those chats stay
 * unknown until they are read themselves or a newer answer covers them.
 */
function covered(sent: number) {
  for (const [name, one] of strangers) if (met(name, one) || one.came < sent) strangers.delete(name);
  if (crowded < sent) crowded = 0;
  whole = Math.max(whole, sent);
  // An answer from before the line broke doesn't hold what was missed. Without its time that can't be told.
  if (!missed || sent > missed) listed = true;
}

/** When the line for messages came back after a break, and since when the list of chats is out of date. */
const signal = { back: 0, old: 0 };

/** What the list of chats says is out of date. The applet reads it once more when the reader goes there. */
function outdate() {
  signal.old = Math.max(Date.now(), signal.old + 1);
  info("socket", { ...signal });
}

const unread = (chat: Chat) => chat.marked || !chat.last.mine && chat.last.at > chat.read;

/** The three lists of chats, and the number on the Inbox tab. */
export const allChats = () => [...chats.values()];

function publishChats() {
  const all = [...chats.values()].filter(chat => chat.last.at > 0).sort((a, b) => number(b.head.pin) - number(a.head.pin) || b.last.at - a.last.at);
  for (const folder of ["inbox", "asks", "hidden"] as const) {
    publish(folder, all.filter(chat => chat.folder === folder).slice(0, 150).map(chat => ({ key: chat.key, value: { kind: "chat", data: {
      ...slim({ ...chat.head, users: undefined, unread: unread(chat), at: chat.last.at, lastId: chat.last.id, text: chat.last.text, mine: chat.last.mine }), users: list(chat.head.users).slice(0, 3),
    } } })));
  }
  const count = all.filter(chat => chat.folder === "inbox" && unread(chat) && !chat.head.muted).length;
  // Without the whole list there may be more or fewer, so then it only says that something is unread.
  const { theirs, unsure } = unmet();
  setMessages(count + theirs + unsure, listed && !theirs && !unsure);
}

function publishHead(chat: Chat) {
  info(`chat:${chat.key}`, { ...slim(chat.head), key: chat.key, me: chat.me, seen: Object.fromEntries(chat.seen) });
}

function publishMessages(chat: Chat) {
  let rows = ordered(chat).filter(message => chat.live.has(message.id));
  if (rows.length > LIVE_MAX) {
    // The oldest of them join the older pages, which nothing replaces.
    const settled = rows.slice(0, rows.length - LIVE_MAX);
    rows = rows.slice(-LIVE_MAX);
    settled.forEach(message => chat.live.delete(message.id));
    accept(`chat:${chat.key}`, { rows: settled.map(entry), append: true, more: hasMore(`chat:${chat.key}`) });
  }
  publish(`chat:${chat.key}`, rows.map(message => ({ key: message.id, value: { kind: "message", data: message.row } })));
}

const entry = (message: Message): Row => ({ key: message.id, kind: "message", data: message.row });

const SHOTS_MAX = 14;

/** The kinds of message that hold a file, a sticker or a song. */
function held(content: Json): { kind: string; body: Json } | null {
  const size = (item: Json) => ({ w: number(item.preview_width), h: number(item.preview_height) });
  switch (content.__typename) {
    case "SlideMessageImageContent":
    case "SlideMessageVideosContent": {
      const all = list(content.attachments ?? content.videos);
      const shots = all.slice(0, SHOTS_MAX).map(item => {
        const file = media(item.attachment_cdn_url);
        const film = content.__typename === "SlideMessageVideosContent";
        return slim({ id: text(item.attachment_fbid, 40), u: media(item.preview_cdn_url) || (film ? "" : file), full: film ? "" : file, video: film ? file : "", ...size(item) });
      });
      return shots.length ? { kind: "media", body: { shots, left: all.length - shots.length } } : null;
    }
    case "SlideMessageAudiosContent": {
      const one = list(content.audio_attachments)[0];
      const u = media(one?.attachment_cdn_url);
      const wave = Array.isArray(one?.waveform_data) ? one.waveform_data.filter((level: unknown) => typeof level === "number") : [];
      return u ? { kind: "voice", body: { voice: { u, ms: number(one!.playable_duration_ms), wave: thin(wave, 40) } } } : null;
    }
    case "SlideMessageAnimatedMediaContent": {
      const one = list(content.animated_media)[0];
      const u = media(one?.attachment_webp_url) || media(one?.preview_cdn_url);
      return u ? { kind: "moving", body: { moving: slim({ u, ...size(one!), alt: text(one!.alt_text, 200), sticker: one!.is_sticker === true }) } } : null;
    }
    case "SlideMessageStoreStickerContent": {
      const u = media(content.preview_url);
      return u ? { kind: "moving", body: { moving: slim({ u, ...size(content), alt: text(content.alt_text, 200), sticker: true }) } } : null;
    }
    case "SlideMessageMusicStickerXMAContent": {
      const title = text(content.audio_track?.title, 200);
      return title ? { kind: "song", body: { song: slim({ title, by: text(content.audio_track.display_artist, 200), cover: media(content.preview_url), u: media(content.audio_track.web_30s_preview_download_url) }) } } : null;
    }
  }
  return null;
}

/** At most [most] of the levels, each the loudest of its stretch, as whole numbers up to 100. */
function thin(levels: number[], most: number): number[] {
  const loudest = Math.max(...levels, 0) || 1;
  const step = Math.max(1, levels.length / most);
  return Array.from({ length: Math.min(most, levels.length) }, (_, at) => Math.round(Math.max(...levels.slice(Math.floor(at * step), Math.max(Math.floor((at + 1) * step), Math.floor(at * step) + 1))) / loudest * 100));
}

/** The first picture and film anywhere in a kind of message that has no reader of its own. */
function files(value: unknown, found: Json = {}, depth = 0): Json {
  if (!value || typeof value !== "object" || depth > 6) return found;
  for (const [name, item] of Object.entries(value)) {
    if (typeof item === "string") {
      const url = media(item);
      if (!url || /icon|avatar|profile/.test(name)) continue;
      const film = /playable|video|\.mp4/.test(`${name} ${new URL(url).pathname}`);
      const sound = /audio/.test(name);
      const slot = sound ? "sound" : film ? "video" : "u";
      if (!found[slot]) { found[slot] = url; if (slot === "u") { found.w = number((value as Json).width); found.h = number((value as Json).height); } }
    } else if (!/icon|sender|user|profile/.test(name)) files(item, found, depth + 1);
  }
  return found;
}

const reactions = (source: Json) => list(source.reactions).map(one => ({ e: text(one.reaction, 20), by: text(one.sender_fbid, 40) })).filter(one => one.e).slice(0, 40);

function message(chat: Chat, source: Json): Message | null {
  const key = text(source.message_id, 200) || text(source.id, 200);
  const at = number(source.timestamp_ms);
  if (!key || !at) return null;
  const by = text(source.sender_fbid, 40);
  const content: Json = source.content ?? {};
  const type = text(content.__typename, 80);
  const xma: Json | null = content.xma && typeof content.xma === "object" ? content.xma : null;
  const said = text(source.text_body, 4000) || text(content.text_body, 4000);
  const system = type === "SlideMessageAdminText";
  let kind = "text";
  let body: Json = { text: said };
  let face = said;
  if (system) {
    kind = "system";
    body = { text: list(content.text_fragments).map(part => text(part.plaintext, 300)).join("") || text(source.igd_snippet, 300) };
  } else if (xma) {
    kind = "card";
    const preview = xma.preview_image ?? {};
    const title = text(xma.header_title_text, 200);
    const about = text(xma.header_subtitle_text, 300);
    const label = text(xma.eyebrow_text, 200);
    face = title || label;
    body = { text: text(content.xma_text_body, 1000) || text(xma.xma_text_body, 1000) || said,
      card: slim({ u: media(preview.url) || media(preview.fallback_url), w: number(preview.width), h: number(preview.height), icon: media(xma.header_icon?.url), title, about, label, to: outside(xma.target_url) }) };
  } else if (type !== "SlideMessageText" || !said) {
    const known = held(content);
    kind = known?.kind ?? "other";
    body = known ? { text: said, ...known.body } : { text: said || text(source.igd_snippet, 300), type: text(source.content_type, 60), files: slim(files(content)) };
  }
  const to = source.replied_to_message;
  const mine = !!chat.me && by === chat.me;
  return { id: key, at, mine, face, system, row: slim({
    id: key, at, by, mine, kind, ...body, reactions: reactions(source), forwarded: source.igd_is_forwarded === true, pinned: source.is_pinned === true,
    edited: list(source.slide_edit_history).length > 0, code: text(source.offline_threading_id, 40),
    reply: source.replied_to_message_id ? slim({ id: text(source.replied_to_message_id, 200), by: text(to?.sender_fbid, 40), text: text(to?.text_body, 200) || text(to?.igd_snippet, 200) || text(to?.content?.xma?.header_title_text, 100) }) : null,
  }) };
}

function add(chat: Chat, source: Json, live: boolean): Message | null {
  const found = message(chat, source);
  if (!found) return null;
  const known = chat.messages.get(found.id);
  // A delayed page or repeated packet must not bring back an unsent line.
  if (known?.row.gone) return known;
  if (known && known.row.kind !== "other" && found.row.kind === "other") {
    // After a break the socket repeats messages with only a line about what they hold, and the full row stays.
    if (list(found.row.reactions).length) known.row = { ...known.row, reactions: found.row.reactions };
    if (live) chat.live.add(known.id);
    return known;
  }
  chat.messages.set(found.id, found);
  if (live) chat.live.add(found.id);
  return found;
}

/** Changes one message the page holds, wherever in the chat it is. */
function change(chat: Chat, name: unknown, edit: (row: Json, message: Message) => void) {
  const found = chat.messages.get(text(name, 200));
  if (!found) return;
  found.row = { ...found.row };
  edit(found.row, found);
  chat.live.add(found.id);
  publishMessages(chat);
}

/** Takes what an answer says of a chat. A short answer leaves out most of it, and what was known then stays. */
function meet(source: Json | null | undefined, folder?: Chat["folder"]): Chat | null {
  if (!source) return null;
  const key = id(source.thread_key) || chatOf(source.thread_fbid ?? source.id)?.key;
  if (!key) return null;
  let chat = chats.get(key);
  if (!chat) {
    if (!Array.isArray(source.users)) return null;
    chats.set(key, chat = { key, me: "", folder: folder ?? "inbox", head: {}, read: 0, marked: false, last: { at: 0, id: "", mine: true, text: "" }, seen: new Map(), messages: new Map(), live: new Set() });
  }
  // A standalone link has no mailbox evidence. Keep its existing placement
  // for navigation, but only a mailbox answer may classify it for reading.
  const changed = folder && folder !== chat.head.folder;
  if (folder) {
    chat.folder = folder;
    chat.head.folder = folder;
  }
  for (const name of [key, source.thread_fbid, source.thread_id, source.id]) if (id(name) || /^\d+$/.test(text(name, 60))) names.set(text(name, 60), key);
  chat.me = text(source.viewer?.interop_messaging_user_fbid, 40) || chat.me;
  // The menu of a chat asks for its people without their names, which says nothing new.
  if (Array.isArray(source.users) && (!source.users.length || source.users.some(user => person(user)))) {
    const nicknames = Array.isArray(source.nicknames) && new Map(list(source.nicknames).map(one => [text(one.participant_fbid ?? one.contact_id, 40), text(one.nickname, 80)]));
    // A short answer names people by their handle alone.
    const known = new Map(list(chat.head.users).map(one => [one.id, one]));
    const users: Json[] = list(source.users).slice(0, 60).flatMap(user => {
      const who = person(user);
      const fbid = text(user.interop_messaging_user_fbid, 40);
      return who ? [{ ...known.get(who.id), ...who, fbid, nick: nicknames ? nicknames.get(fbid) || undefined : known.get(who.id)?.nick }] : [];
    });
    // Instagram names nobody in the chat that people have with themselves. The desktop page needs to know it too, and never starts this module.
    const group = typeof source.is_group === "boolean" ? source.is_group : chat.head.group ?? users.length > 1;
    const self = !users.length && !group ? viewer(document) : null;
    if (self) users.push({ id: self.id, handle: self.handle, name: self.name, pic: self.avatar, fbid: chat.me, nick: undefined });
    chat.head = { ...chat.head, title: source.thread_title === undefined ? chat.head.title : text(source.thread_title, 200), users, group, image: media(source.thread_image_url) };
  }
  if (typeof source.is_muted === "boolean") chat.head.muted = source.is_muted;
  if (typeof source.is_pin === "boolean") chat.head.pin = source.is_pin;
  if (typeof source.reachability_status === "string") chat.head.reach = text(source.reachability_status, 80);
  if (typeof source.marked_as_unread === "boolean") chat.marked = source.marked_as_unread;
  for (const receipt of list(source.slide_read_receipts)) receiptOf(chat, receipt);
  if (changed && knows(`chat:${chat.key}`)) publishHead(chat);
  return chat;
}

function receiptOf(chat: Chat, receipt: Json) {
  const who = text(receipt.participant_fbid, 40);
  const at = number(receipt.watermark_timestamp_ms);
  if (!who || !at) return;
  if (who === chat.me) chat.read = Math.max(chat.read, at);
  else chat.seen.set(who, Math.max(chat.seen.get(who) ?? 0, at));
}

function latest(chat: Chat, source: Json | undefined) {
  if (!source) return;
  const at = number(source.timestamp_ms);
  // Without its time nothing tells whether it was read.
  if (!at) { if (!holds(chat, text(source.message_id, 200))) arrived(chat.key, source); return; }
  const key = text(source.message_id, 200);
  if (at < chat.last.at || chat.messages.get(key)?.row.gone || key === chat.last.id && chat.last.revised) return;
  const mine = !!chat.me && text(source.sender_fbid, 40) === chat.me;
  // Only some answers say "You:" themselves, so a text of one's own is always named here.
  const said = text(source.text_body, 200) || text(source.content?.text_body, 200);
  const snippet = text(source.igd_snippet, 200);
  const kind = text(source.content?.__typename, 80) + " " + text(source.content_type, 60);
  const shared = /\/reel[s]?\//.test(outside(source.content?.xma?.target_url)) || /clip|reel/i.test(kind) ? "Shared a reel"
    : source.content?.xma || /media_share|postshare/i.test(kind) ? "Shared a post"
    : /image|video|audio|attachment/i.test(kind) ? "Shared media" : "";
  const preview = said || shared;
  const previous = key && key === chat.last.id ? chat.last.text : "";
  chat.last = { at, id: key, mine, text: mine && preview ? `You: ${preview}` : snippet || preview || previous };
}

function thread(source: Json, asked: { variables: Json }) {
  const chat = meet(source);
  if (!chat) return;
  const sources = nodes(source.slide_messages);
  for (const one of sources) add(chat, one, true);
  latest(chat, sources[0]);
  const pinned = list(source.pinned_messages).map(one => text(one.message_id, 200)).filter(Boolean);
  for (const one of pinned) { const held = chat.messages.get(one); if (held) held.row = { ...held.row, pinned: true }; }
  publishHead(chat);
  publishMessages(chat);
  publishChats();
  // Its rows are live, so this only says that the chat was read and whether it goes further back.
  accept(`chat:${chat.key}`, { rows: [], append: false, more: source.slide_messages?.page_info?.has_next_page === true });
  // The address may have named the chat by another of its numbers.
  const name = id(asked.variables.thread_fbid);
  if (name && name !== chat.key) { names.set(name, chat.key); info(`chat:${name}`, { key: chat.key }); }
}

export const directAnswers = {
  get_slide_mailbox_for_iris_subscription: (value: Json, asked: { variables: Json; path: string }, whole: Json) => {
    const asks = "spamMailbox" in whole || "older_requests" in value;
    const read = (source: Json | null | undefined, folder: Chat["folder"]) => {
      const chat = meet(source, folder);
      if (chat) latest(chat, nodes(source!.slide_messages)[0]);
      return chat;
    };
    const found = nodes(value.threads_by_folder).map(node => read(node.as_ig_direct_thread, asks ? "asks" : chatOf(node.id)?.folder ?? "inbox"));
    for (const node of list(value.pinned_threads_v2)) { const chat = read(node.as_ig_direct_thread ?? node, "inbox"); if (chat) chat.head.pin = true; }
    if (asks) for (const node of nodes(whole.spamMailbox?.threads_by_folder)) read(node.as_ig_direct_thread, "hidden");
    const full = asks || nodes(value.threads_by_folder).some(node => Array.isArray(node.as_ig_direct_thread?.users)) || !asked.variables.folder && !found.length;
    if (full && !asks && !asked.variables.cursor) covered(askedAt());
    publishChats();
    if (full) accept(asks ? "asks" : "inbox", {
      rows: found.flatMap(chat => (chat ? [{ key: chat.key, kind: "chat" }] : [])), append: !!asked.variables.cursor, more: value.threads_by_folder?.page_info?.has_next_page === true,
    });
  },
  get_slide_thread_nullable: (value: Json, asked: { variables: Json }) => { if (value.as_ig_direct_thread) thread(value.as_ig_direct_thread, asked); },
  /** Older messages, asked for by scrolling back. */
  fetch__SlideThread: (value: Json, asked: { variables: Json }) => {
    const source = value.as_ig_direct_thread;
    const chat = chatOf(source?.thread_fbid ?? source?.id ?? asked.variables.id) ?? chatOf(asked.variables.id);
    if (!chat || !source?.slide_messages) return;
    const rows = nodes(source.slide_messages).map(one => add(chat, one, false)).filter(one => one !== null);
    accept(`chat:${chat.key}`, { rows: rows.map(entry), append: true, more: source.slide_messages.page_info?.has_next_page === true });
  },
  /** What everyone is called in a chat, and who lets whom change that. */
  ig_direct_viewer_thread_from_fbid: (value: Json) => {
    const chat = chatOf(value.thread_id ?? value.id);
    if (!chat || !Array.isArray(value.nicknames_setting)) return;
    const called = new Map(list(value.nicknames).map(one => [text(one.eimu_id, 40), text(one.nickname, 80)]));
    const allowed = new Map(list(value.nicknames_setting).map(one => [text(one.user_igid, 40), text(one.nickname_setting, 40)]));
    const who = (user: Json, me: boolean) => ({ id: text(user.id, 40), handle: text(user.username, 60), name: text(user.fullName, 200), pic: media(user.profilePicUrl), fbid: text(user.interop_messaging_user_fbid, 40),
      nick: called.get(text(user.interop_messaging_user_fbid, 40)) ?? "", locked: !me && (allowed.get(text(user.id, 40)) === "ONLY_YOU" || allowed.get(text(user.id, 40)) === "PEOPLE_YOU_FOLLOW" && user.friendship_status?.followed_by !== true) });
    const self = value.viewer ? [who(value.viewer, true)] : [];
    const people = [...self, ...list(value.users).filter(user => user.id !== value.viewer?.id).slice(0, 60).map(user => who(user, false))].filter(one => one.id && one.handle);
    calls.set(chat.key, { setting: allowed.get(self[0]?.id ?? "") ?? "", people });
    info(`nicknames:${chat.key}`, calls.get(chat.key)!);
  },
  igd_detect_and_translate_text_content_query: (value: Json, asked: { variables: Json }) => {
    const key = text(asked.variables.message_id, 200);
    // The question holds the words it asks about. An answer about the words before may come last, and changes nothing then.
    const words = text(asked.variables.content, 4000);
    const message = allChats().map(chat => chat.messages.get(key)).find(one => one);
    if (!message || !words || words !== message.face && translated(message)) return;
    foreign.set(key, words);
    info(`translation:${key}`, { of: words, text: text(list(value)[0]?.translated_text, 4000) });
  },
  response: (value: Json) => { if (Array.isArray(value.inbox_tray_items)) { notes = list(value.inbox_tray_items).flatMap(note); publishNotes(); } },
};

// A missing local thread alone is not evidence of an empty conversation.
let empty = "";
export const emptyAt = (name: string) => !!name && name === empty && !chatOf(name);

/** Someone with whom there is no chat yet. */
export function emptyChat(variables: Json) {
  const name = id(variables.thread_fbid);
  empty = name;
  if (name && !chatOf(name)) accept(`chat:${name}`, { rows: [], append: false, more: false });
}

function note(source: Json): Json[] {
  const key = text(source.inbox_tray_item_id, 60);
  const what = source.note_dict;
  const who = person(list(source.pog_info?.pog_users)[0]);
  const owner = text(what?.author_id, 40) || text(who?.id, 40);
  const me = page && viewer(page.document);
  if (!key || !what || who && who.id !== owner) return [];
  return [{ key, who: who ?? (me && me.id === owner ? { id: me.id, handle: me.handle, name: me.name, pic: me.avatar } : null), text: text(what.text, 300), at: number(what.created_at), close: number(what.audience) === 1, mine: !!me && me.id === owner }];
}

function publishNotes() {
  publish("notes", notes.filter(one => one.who).slice(0, 100).map(one => ({ key: one.key, value: { kind: "note", data: one } })));
}

/** What a finished change of ours means for the chats here. The socket says the same, and only while it is connected. */
export function directWrote(name: string, variables: Json, reply: Json | null) {
  const data = reply?.data;
  const chat = chatOf(variables.metadata?.ig_thread_igid ?? variables.ig_thread_igid ?? variables.thread_fbid ?? variables.thread_id ?? variables.input?.thread_id ?? variables.send_data?.thread_id);
  if (/^IGDirect\w*SendMutation$/.test(name) && chat) {
    const refused = holdsAny(reply) ? 0 : number(list(reply?.errors)[0]?.code);
    if (refused || chat.head.refused) { chat.head = { ...chat.head, refused }; publishHead(chat); }
  }
  if (!data || denies(reply)) return;
  if (data.xdt_create_inbox_tray_item?.inbox_tray_item) {
    notes = [...note(data.xdt_create_inbox_tray_item.inbox_tray_item), ...notes.filter(one => !one.mine)];
    publishNotes();
  }
  if (!chat) return;
  const nicknames = data.xig_direct_change_nickname_with_validated_nickname?.nicknames;
  if (Array.isArray(nicknames)) {
    const called = new Map(list(nicknames).map(one => [text(one.eimu_id, 40), text(one.nickname, 80)]));
    chat.head = { ...chat.head, users: list(chat.head.users).map(user => ({ ...user, nick: called.get(user.fbid) || undefined })) };
    recall(chat, known => ({ ...known, people: known.people.map(one => ({ ...one, nick: called.get(one.fbid) ?? "" })) }));
    publishHead(chat);
    publishChats();
  }
  if (data.xig_direct_change_nickname_settings_with_validated_setting) recall(chat, known => ({ ...known, setting: text(variables.data?.nickname_setting, 40) }));
  if (data.xig_direct_mute_thread_with_fbid) mute(chat, data.xig_direct_mute_thread_with_fbid.is_muted === true);
}

function recall(chat: Chat, edit: (known: { setting: string; people: Json[] }) => { setting: string; people: Json[] }) {
  const known = calls.get(chat.key);
  if (!known) return;
  calls.set(chat.key, edit(known));
  info(`nicknames:${chat.key}`, calls.get(chat.key)!);
}

function fresh(chat: Chat, source: Json) {
  add(chat, source, true);
  latest(chat, source);
  publishMessages(chat);
  publishChats();
}

const react = (chat: Chat, name: unknown, by: string, emoji: string) => change(chat, name, row => {
  row.reactions = [...list(row.reactions).filter(one => one.by !== by), ...(emoji ? [{ e: emoji, by }] : [])];
});
/** The inbox can have a preview without having opened the message itself. */
function revise(chat: Chat, name: unknown, words: string | null) {
  const key = text(name, 200);
  if (!key || chat.messages.get(key)?.row.gone) return;
  change(chat, key, (row, message) => {
    if (words !== null) {
      row.text = message.face = words;
      row.edited = true;
    } else {
      for (const field of Object.keys(row)) if (!["id", "at", "by", "mine"].includes(field)) delete row[field];
      row.gone = true;
      message.face = "";
    }
  });
  if (chat.last.id !== key) return;
  chat.last.revised = true;
  chat.last.text = words === null ? "Message unavailable" : (chat.last.mine ? "You: " : "") + words.slice(0, 200);
  publishChats();
}
function mute(chat: Chat, on: boolean) { chat.head = { ...chat.head, muted: on }; publishHead(chat); publishChats(); }

/** One change from the socket. */
function update(source: Json) {
  const chat = chatOf(source.thread_fbid ?? source.message?.thread_fbid ?? source.thread_id);
  if (!chat) {
    const name = text(source.thread_fbid ?? source.message?.thread_fbid ?? source.thread_id, 60);
    if (!name || !source.message?.message_id) return;
    const first = arrived(name, source.message);
    publishChats();
    // One chat is asked about once until the list was read, however much it says.
    if (first || signal.old <= whole) outdate();
    return;
  }
  const type = text(source.__typename, 80).replace(/^SlideUQPP/, "");
  const by = text(source.reaction?.sender_fbid ?? source.sender_fbid, 40);
  if (source.message?.message_id) {
    receiptOf(chat, source.thread_read_state_effect ?? {});
    // The socket also repeats messages, at times without their reactions. Taking one back is news of its own, so that says nothing.
    const known = chat.messages.get(source.message.message_id);
    const waited = strangers.has(chat.key);
    if (!known || !list(source.message.reactions).length && !list(known.row.reactions).length) fresh(chat, source.message);
    // It came without a time, so the list of chats has to say whether it was read.
    if (!number(source.message.timestamp_ms) && strangers.has(chat.key) && (!waited || signal.old <= whole)) outdate();
    // Words sent from another device mean the chat was read there.
    if (chat.me && text(source.message.sender_fbid, 40) === chat.me) { chat.read = Math.max(chat.read, number(source.message.timestamp_ms)); chat.marked = false; publishChats(); }
  } else if (type === "CreateReaction") react(chat, source.message_id, by, text(source.reaction?.reaction, 20));
  else if (type === "DeleteReaction") react(chat, source.message_id, by, "");
  else if (type === "EditMessage" && typeof source.text_body === "string") revise(chat, source.message_id, text(source.text_body, 4000));
  else if (type === "DeleteMessage") revise(chat, source.message_id, null);
  else if (type === "PinUnpinMessage") {
    const ids = (value: unknown) => (Array.isArray(value) ? value : []).map(one => (typeof one === "string" ? one : one?.message_id));
    for (const one of ids(source.pinned_messages)) change(chat, one, row => { row.pinned = true; });
    for (const one of ids(source.unpinned_messages)) change(chat, one, row => { delete row.pinned; });
  } else if (type === "ChangeMuteSettings") mute(chat, source.is_muted_now === true);
  else if (type === "PinnedThread") { chat.head = { ...chat.head, pin: source.is_pinned !== false && source.pinned !== false }; publishHead(chat); publishChats(); }
  else if (type === "IGMarkThreadUnread") { chat.marked = source.marked_as_unread !== false; publishChats(); }
  else if (type === "MarkRead" || type === "ReadReceipt") {
    receiptOf(chat, { participant_fbid: source.participant_fbid ?? source.actor_fbid ?? (type === "MarkRead" ? chat.me : ""), watermark_timestamp_ms: source.watermark_timestamp_ms });
    if (type === "MarkRead") chat.marked = false;
    publishHead(chat);
    publishChats();
  } else if (type === "ThreadName") { chat.head = { ...chat.head, title: text(source.thread_name ?? source.name, 200) || chat.head.title }; publishHead(chat); publishChats(); }
  else if (type === "DeleteThread") { chats.delete(chat.key); publishChats(); }
}

/** The end of the array that starts at [from], by its brackets. Other text follows it. */
function closing(source: string, from: number): number {
  let depth = 0;
  let quoted = false;
  for (let at = from; at < source.length; at++) {
    const letter = source[at];
    if (quoted) { if (letter === "\\") at++; else if (letter === '"') quoted = false; }
    else if (letter === '"') quoted = true;
    else if (letter === "[" || letter === "{") depth++;
    else if ((letter === "]" || letter === "}") && !--depth) return at + 1;
  }
  return -1;
}

const plain = new TextDecoder();

/** A frame is a few bytes, then `{"payload": …}`. The payload is a binary wrapper in base64 around one array. */
function frame(data: string | ArrayBuffer): Json[] {
  const whole = typeof data === "string" ? data : plain.decode(data);
  const start = whole.indexOf('{"');
  if (start < 0) return [];
  const payload = JSON.parse(whole.slice(start, closing(whole, start))).payload;
  if (typeof payload !== "string") return [];
  const inner = plain.decode(Uint8Array.from(atob(payload), letter => letter.charCodeAt(0)));
  const from = inner.indexOf("[{");
  const to = from < 0 ? -1 : closing(inner, from);
  return to < 0 ? [] : list(readJson(inner.slice(from, to))).flatMap(one => list(one.data?.slide_delta_processor));
}

export function startDirect(runtime: PageRuntime) {
  page = runtime;
  let dropped = false;
  page.net.tapSocket(["/ws/lightspeed"], ({ event, data }: SocketEvent) => {
    if (event === "close") dropped = true;
    // What came while the line was down is not sent again. The applet decides which page to read once more for it, and when.
    if (event === "open" && dropped) {
      dropped = false;
      listed = false;
      missed = signal.back = Math.max(Date.now(), missed + 1);
      publishChats();
      info("socket", { ...signal });
    }
    if (event !== "message" || data === undefined) return;
    let changes: Json[] = [];
    try { changes = frame(data); } catch { /* Frames that are not about chats have other forms. */ }
    for (const one of changes) try { update(one); } catch { console.warn("Instagram: a change in a chat did not read"); }
  });
}
