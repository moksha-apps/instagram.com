import type { Command, CommandContext, NetResponse } from "@moksha/page";
import { answersOnly, button, composer, EDITOR, here, isSend, open, owns, plain, press, pressBeside, REMOVE, reset, rowButton, SEND, SOON, TRAY, TRAY_TAB, written } from "./chat.ts";
import { pictures } from "./compose.ts";
import { locate } from "./dom.ts";
import { begin, mark, pick, settled, type Call } from "./evidence.ts";
import { accept, replies, type Row } from "./store.ts";
import { id, list, media, number, slim, text, type Json } from "./values.ts";

/** What a chat can send besides words: a file, and the stickers, GIFs and songs the website offers. */
type Kind = "sticker" | "gif" | "song";
const TABS: Kind[] = ["sticker", "gif", "song"];
const FILE = 'input[type="file"]';
const FIND = 'input[placeholder^="Search stickers"],input[placeholder^="Search GIPHY"],input[placeholder^="Search music"]';
const TILE = '[role="button"][aria-label^="Send Animated Image"]';
/** The arrow of the small player that a chosen song gets. It has no name of its own. */
const SEND_SONG = '[role="button"]:not(:has([role="button"])):has(path[d^="m22.887 12.57"])';
const KEPT_MAX = 12;

let last = "";
/** When the file that waits now was handed over. */
let handed = 0;
/** Rows of the latest lists, for when the website shows one again without asking Instagram. */
const kept = new Map<string, Row[]>();

/** Instagram names a file once it has all of it. The two layouts of the website upload to different addresses. */
export const UPLOADS = ["/ajax/mercury/upload.php", "rupload.instagram.com/messenger_"];
export function uploaded({ url, method, status, body, sentAt }: NetResponse): string {
  if (method !== "POST") return "";
  const { origin, pathname } = new URL(url, location.origin);
  if (!(origin === location.origin && pathname === UPLOADS[0]) &&
      !(origin === "https://rupload.instagram.com" && pathname.startsWith("/messenger_"))) return "";
  // A file of an earlier message may finish only now, and must not be taken for the one that waits.
  if (sentAt === undefined || sentAt < handed) return "";
  const media = status === 200 ? /"(?:media_id|fbid)"\s*:\s*"?(\d+)/.exec(body)?.[1] : null;
  if (media) last = media;
  return media ?? "";
}

const key = (kind: Kind, query: unknown) => `tiles:${kind}:${text(query, 100)}`;
const kindOf = (name: string): Kind => /Gifs/.test(name) ? "gif" : /Music/.test(name) ? "song" : "sticker";
/** Tiles have no id on the page. The file of the picture is the same there as in the answer. */
const file = (url: string) => /\/([\w.-]+)(?:\?|$)/.exec(url)?.[1] ?? "";

export const trayList = (name: string, variables: Json) => key(kindOf(name), variables.search_query ?? variables.params?.q);

function give(name: string, rows: Row[]) {
  kept.delete(name);
  kept.set(name, rows);
  if (kept.size > KEPT_MAX) kept.delete(kept.keys().next().value!);
  accept(name, { rows, append: false, more: false });
}

export function tiles(name: string, variables: Json, value: Json) {
  const kind = kindOf(name);
  const seen = new Set<string>();
  give(trayList(name, variables), list(value.sections?.edges).flatMap(({ node }) => list(node?.stickers?.edges)).flatMap(({ node }) => {
    const look = kind === "gif" ? node?.animated_info?.mp4 : node?.animated_info?.webp;
    const u = media(look?.url);
    // A GIF has GIPHY's own name, which is letters and digits.
    const key = /^\w{1,64}$/.exec(text(node?.id))?.[0];
    if (!u || !key || seen.has(key)) return [];
    seen.add(key);
    return [{ key, kind, data: { u, file: file(u), w: number(look.width), h: number(look.height), alt: text(node.alt_text, 120) } }];
  }));
}

export function songs(variables: Json, value: Json) {
  const name = key("song", variables.params?.q);
  // The website also searches for nothing when its panel opens, which finds nothing.
  if (!value.items?.edges && name === key("song", "")) return;
  const all: Json[] = value.items?.edges ? list(value.items.edges).map(({ node }) => node) : list(value.items);
  const rows = all.flatMap((item): Row[] => {
    const track = item?.track ?? item;
    const key = id(track?.audio_cluster_id);
    const cover = media(track?.cover_artwork_uri);
    return key && cover ? [{ key, kind: "song", data: slim({ cover, file: file(cover), title: text(track.title, 200), by: text(track.display_artist, 200), ms: number(track.duration_in_ms), u: media(track.web_30s_preview_download_url) }) }] : [];
  });
  const before = variables.cursor ? kept.get(name) ?? [] : [];
  give(name, [...before, ...rows.filter(row => !before.some(old => old.key === row.key))]);
}

const chosen = (doc: Document) => [...doc.querySelectorAll(TRAY_TAB)].findIndex(tab => tab.getAttribute("aria-selected") === "true");
const typed = (doc: Document) => doc.querySelector<HTMLInputElement>(FIND)?.value.trim() ?? "";

/** Opens the website's panel at one of its lists. The button of the panel also closes it. */
function reach(doc: Document, kind: Kind, query: string) {
  const at = TABS.indexOf(kind);
  const open = doc.querySelector(TRAY_TAB) !== null;
  const toggle = button(doc, TRAY);
  if (!open && !toggle) throw new Error("Instagram offers no stickers here");
  const there = open && chosen(doc) === at;
  return [
    ...(open ? [] : [press(toggle!)]),
    ...(there || !open && at === 0 ? [] : [{ op: "click" as const, target: { css: TRAY_TAB, nth: at }, ...SOON }]),
    ...(there && typed(doc) === query || !there && !query ? [] : [{ op: "fill" as const, target: { css: FIND }, value: query, ...SOON }]),
  ];
}

const files: Record<"attach" | "send", Command<any>> = {
  /** Hands one file to the website, which starts to upload it at once. Nothing is sent by this. */
  attach: ({ document }: CommandContext, args: Call & { chat: string; files: string[]; reply?: string }) => {
    open(document, args.chat);
    if (!document.querySelector(FILE) || !composer(document)) throw new Error("Instagram takes no files here");
    pictures(true);
    last = "";
    handed = Date.now();
    const clear = written(document) ? [{ op: "press" as const, target: { css: EDITOR }, key: "a", modifiers: ["Control" as const], ...SOON }, { op: "press" as const, target: { css: EDITOR }, key: "Backspace", ...SOON }] : [];
    const before = [...reset(document), ...clear];
    return {
      steps: [...before, ...(args.reply ? [pressBeside(rowButton(document, args.reply, /^Reply to message/))] : []),
        { op: "attachFiles", target: { css: FILE }, files: args.files }],
      guard: (element: Element | null, completed: number) => {
        handed = Date.now();
        return owns(document, args.chat) && (!args.reply || completed !== before.length || answersOnly(document, args.reply, element));
      },
      until: () => {
        if (document.querySelectorAll(REMOVE).length !== 1) return false;
        mark(args);
        return true;
      },
      deadlineMs: 14_000,
    };
  },

  /** Sends the file that was handed over, and only that one. */
  send: ({ document }: CommandContext, args: Call & { chat: string; media: string; reply?: string }) => {
    open(document, args.chat);
    const ready = () => owns(document, args.chat) && document.querySelectorAll(REMOVE).length === 1 && last === args.media && !written(document) && !!button(document, "Cancel reply") === !!args.reply;
    if (!ready()) throw new Error("The file is no longer waiting on the page");
    return {
      steps: [SEND],
      guard: (element: Element | null) => {
        if (!isSend(element) || !ready()) return false;
        begin({ ...pick(args), question: /^IGDirectMediaSendMutation$/, names: variables => String(variables.attachment_fbid) === args.media,
          proof: reply => !!reply.data?.xig_direct_media_send_with_slide_messaging_response?.message_id });
        return true;
      },
      until: () => { const done = settled(args.submissionId); if (done) pictures(false); return done; },
      deadlineMs: 14_000,
    };
  },

};

/** On a phone the website takes photos only, and has no stickers. Its desktop page takes and has everything. */
export const tray: Record<string, Command<any>> = {
  attachMedia: files.attach,
  sendMedia: files.send,
  deskFile: files.attach,
  deskFileSend: files.send,

  deskTiles: ({ document }: CommandContext, args: Call & { chat: string; kind: Kind; query: string }) => {
    here(document, args.chat);
    const name = key(args.kind, args.query);
    const before = replies(name);
    const steps = reach(document, args.kind, args.query);
    const from = Date.now();
    return {
      // What is open there already is only touched, since the host counts a command by its input.
      steps: steps.length ? steps : [{ op: "scroll", target: { css: FIND }, to: "intoView" }],
      until: () => {
        if (replies(name) > before) return true;
        const known = kept.get(name);
        if (known && Date.now() - from > 1_500) give(name, known);
        return false;
      },
      deadlineMs: 13_000,
    };
  },

  /** Pressing a sticker or a GIF sends it. A song is chosen first, and sent from its small player. */
  deskTile: ({ document }: CommandContext, args: Call & { chat: string; kind: Kind; query: string; id: string; file: string; title: string }) => {
    open(document, args.chat);
    if (!/^[\w.-]{4,}$/.test(args.file)) throw new Error("The tile has no picture to find it by");
    const look = `[src*="/${args.file}"]`;
    const css = args.kind === "song" ? `[role="button"]:has(img${look})` : `${TILE}:has(img${look},video${look},source${look})`;
    // Songs of one album share their cover, so a song is also known by its title. The small player of a song that was chosen before looks alike.
    const songs = args.kind === "song";
    if (songs && !args.title) throw new Error("The song has no title to find it by");
    const right = (element: Element | null) => !!element?.matches(css) && (!songs || !element.querySelector(SEND_SONG) && plain(element.textContent ?? "").includes(plain(args.title)));
    const shown = [...document.querySelectorAll(css)].find(right);
    const steps = [
      ...(shown ? [] : reach(document, args.kind, args.query)),
      { op: "click" as const, target: shown ? locate(shown) : { css, ...(songs ? { text: args.title } : {}), nth: 0 }, force: true, timeoutMs: 8_000 },
      ...(args.kind === "song" ? [{ op: "click" as const, target: { css: SEND_SONG }, ...SOON }] : []),
    ];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        if (!owns(document, args.chat)) return false;
        if (songs && completed === steps.length - 2 || !songs && completed === steps.length - 1) { if (!right(element)) return false; }
        if (completed < steps.length - 1) return true;
        begin({ ...pick(args), question: songs ? /^IGDirectMusicStickerShareMutation$/ : /^IGDirect(StoreSticker|AnimatedMedia)SendMutation$/,
          names: ({ data }) => String(songs ? data?.audio_asset_id : data?.sticker_id) === args.id,
          proof: reply => Object.values<Json>(reply.data ?? {}).some(answer => !!answer?.message_id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },
};
