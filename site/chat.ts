import type { Command, CommandContext, Step } from "@moksha/page";
import { chatOf, isEmpty, noteKeys, ordered, others, outdated, ownNote, translated, type Chat, type Message } from "./direct.ts";
import { keptNumber, locate } from "./dom.ts";
import { already, begin, became, made, mark, pick, settled, type Call } from "./evidence.ts";
import { viewer } from "./identity.ts";
import { replies } from "./store.ts";
import { list, text, type Json } from "./values.ts";

const ROW = '[role="group"]:has([role="article"][aria-roledescription="message"])';
/** The cross on a file that waits beside the words. */
export const REMOVE = '[role="button"][aria-label^="Remove attachment"],button[aria-label^="Remove attachment"],[role="button"]:has(svg[aria-label^="Remove attachment"])';
/** The panel of stickers, GIFs and songs. */
export const TRAY = "Choose a GIF or sticker";
export const TRAY_TAB = '[role="dialog"] [role="tab"]';
export const EDITOR = '[role="textbox"][data-lexical-editor="true"]';
const DIALOG = '[role="dialog"]';

interface Said extends Call { chat: string; id: string }

/** The chat whose address the page is at. */
export function here(doc: Document, name: string): Chat {
  const chat = chatOf(name);
  if (!chat || chatOf(/^\/direct\/t\/(\d+)\//.exec(doc.location.pathname)?.[1]) !== chat) throw new Error("The chat is not on the page");
  return chat;
}

/**
 * Whether the message box on the page is this chat’s. The address changes a moment before the page does, and until then the
 * box still belongs to the chat before. The bar above the box names the people in it. [who] is the handle of the one
 * a first message is for, before which Instagram has no chat to speak of.
 */
export function owns(doc: Document, name: string, who = ""): boolean {
  const chat = chatOf(name);
  const at = /^\/direct\/t\/(\d+)\//.exec(doc.location.pathname)?.[1];
  if (chat ? chatOf(at) !== chat : !isEmpty(name) || at !== name || doc.querySelector(ROW)) return false;
  let bar = button(doc, "Conversation information");
  if (!bar || !composer(doc)) return false;
  while (bar.parentElement && !bar.parentElement.querySelector(EDITOR) && !bar.parentElement.querySelector(ROW)) bar = bar.parentElement;
  const users = list(chat?.head.users);
  const links = [...bar.querySelectorAll("a[href]")].map(link => link.getAttribute("href")!.toLowerCase());
  if (!chat || !chat.head.group && !alone(doc, chat)) {
    const handle = chat ? text(users[0]?.handle, 60) : who;
    return !!handle && links.includes(`/${handle.toLowerCase()}/`);
  }
  // Only a chat with one other person has a link in its bar, to that person.
  if (links.some(link => /^\/[\w.]+\/$/.test(link)) || !named(doc, bar, chat)) return false;
  // Two groups, or a group and a person, can be called the same. Only their messages tell them apart then, and without that nothing is sent.
  const alike = others(chat).filter(other => named(doc, bar!, other));
  if (!alike.length) return true;
  // Words can be the same in any chat, so the numbers of the messages decide.
  const shown = [...doc.querySelectorAll(ROW)].map(numbered).filter(Boolean);
  return shown.some(id => chat.messages.has(id)) && !shown.some(id => alike.some(other => other.messages.has(id)));
}

/** The reader's chat with themselves. */
const alone = (doc: Document, chat: Chat) => !chat.head.group && list(chat.head.users)[0]?.id === (viewer(doc) || null)?.id;

/** Whether the bar over the messages can be this chat's, going by what it is called. */
function named(doc: Document, bar: Element, chat: Chat): boolean {
  const { group, title } = chat.head;
  const self = alone(doc, chat);
  // The whole name has to be there: "Family" is also the start of "Family trip".
  const called = (self || group && !title ? [] : group ? [title] : list(chat.head.users).slice(0, 1).flatMap(user => [user.nick, user.name, user.handle])).map(name => plain(text(name, 200))).filter(Boolean);
  if (called.length || !group && !self) return [bar, ...bar.querySelectorAll("*")].some(part => called.includes(plain(part.textContent ?? "")));
  // A group without a name of its own is called by its people, of whom only the first few fit. The chat with oneself may have a word after the name.
  // The titles of the icons stand right against it, so every piece of text counts as words of its own.
  const pieces: string[] = [];
  const texts = doc.createTreeWalker(bar, NodeFilter.SHOW_TEXT);
  while (texts.nextNode()) pieces.push(texts.currentNode.nodeValue ?? "");
  const words = pieces.join(" ").replace(/\s+/g, " ");
  const says = (value: unknown) => {
    const name = text(value, 200).replace(/\s+/g, " ").trim();
    for (let at = name ? words.indexOf(name) : -1; at >= 0; at = words.indexOf(name, at + 1)) {
      if (!/[\p{L}\p{N}_]$/u.test(words.slice(0, at)) && !/^[\p{L}\p{N}_]/u.test(words.slice(at + name.length))) return true;
    }
    return false;
  };
  const users = list(chat.head.users);
  return users.length > 0 && users.filter(user => says(user.nick) || says(user.name) || says(user.handle)).length >= Math.min(2, users.length);
}

/** The chat whose message box is on the page. Anything that is typed or sent needs this and not only the address. */
export function open(doc: Document, name: string): Chat {
  const chat = here(doc, name);
  if (!owns(doc, name)) throw new Error("The page still shows another chat");
  return chat;
}

export const label = (element: Element) => element.getAttribute("aria-label") ?? element.querySelector("svg[aria-label]")?.getAttribute("aria-label") ?? "";
export const button = (root: ParentNode, name: string | RegExp) => [...root.querySelectorAll('[role="button"],button')].find(element => {
  const said = label(element) || (element.textContent?.trim() ?? "");
  return typeof name === "string" ? said === name : name.test(said);
}) ?? null;

export const plain = (words: string) => words.replace(/[\s\ufe0f]+/g, "");

/** The details of a chat cover it. They have a Back of their own, over the chat's, which would leave the chat. */
export function detailsBack(doc: Document) {
  if (!doc.querySelector('[role="switch"]')) return null;
  return [...doc.querySelectorAll<HTMLElement>('[role="button"]:has([aria-label="Back"])')].find(element => {
    const at = element.getBoundingClientRect();
    return at.width > 0 && element.contains(doc.elementFromPoint(at.x + at.width / 2, at.y + at.height / 2));
  }) ?? null;
}

/** Opens the details of the chat. Those left open may belong to the chat before, so they are closed first. */
export function details(doc: Document): Step[] {
  const info = button(doc, "Conversation information");
  if (!info) throw new Error("The chat has no details on the page");
  const back = detailsBack(doc);
  const toggle = { css: '[role="switch"]' };
  if (!back && doc.querySelector(toggle.css)) throw new Error("Other details are open");
  return [...(back ? [press(back), { op: "wait" as const, for: { target: toggle, state: "detached" as const }, timeoutMs: 4_000 }] : []), press(info)];
}

/** What the website calls a message in its row, where that is certain. */
function called(message: Message): string {
  const { kind, shots, moving } = message.row;
  if (kind === "text") return "message";
  if (kind === "voice") return "voice message";
  if (kind === "moving") return moving?.sticker ? "sticker" : "GIF";
  return kind === "media" && shots?.length === 1 ? (shots[0].video ? "video" : "photo") : "";
}

/** The message's own number, which the website leaves in its row. */
const numbered = (row: Element) => row.querySelector('[id^="double_tappable_id.mid."]')?.id.slice("double_tappable_id.".length) ?? "";

/** The message that a menu, a question or a button on the page is about, going by what the website itself keeps for it. */
const messageOf = (element: Element | null) => keptNumber(element, /^mid\./);

/** The one row that carries this message's own number. Only this row may be changed, answered or reacted to. */
function exactRow(doc: Document, id: string): Element | null {
  const found = [...doc.querySelectorAll(ROW)].filter(row => (numbered(row) || messageOf(row.querySelector('[role="article"]'))) === id);
  return id.startsWith("mid.") && found.length === 1 ? found[0]! : null;
}

/** Whether a row on the page can be this message, for finding the way through a long chat. By its number, or else the same side, the same sort, and its words. */
function fits(row: Element, message: Message, me: string): boolean {
  const number = numbered(row);
  if (number && message.id.startsWith("mid.")) return number === message.id;
  const react = button(row, /^React to message from /);
  if (react && (label(react).slice("React to message from ".length) === me) !== message.mine) return false;
  const words = row.querySelector('[role="article"]')!.textContent ?? "";
  const sort = /^(?:Un)?like (message|photo|video|voice message|sticker|GIF)(?:: | from )/i.exec(words)?.[1];
  const name = called(message);
  return (!sort || !name || sort === name) && (!message.face || plain(words).includes(plain(message.face)));
}

function pane(doc: Document): Element | null {
  let at = doc.querySelector(ROW)?.parentElement ?? null;
  while (at && !(at.scrollHeight > at.clientHeight + 4 && /auto|scroll/.test(doc.defaultView!.getComputedStyle(at).overflowY))) at = at.parentElement;
  return at;
}

/** Up to two places where the rows on the page fit the messages known here. A row can lack its number, so the whole run of them has to match. */
function places(doc: Document, chat: Chat): { rows: Element[]; known: Message[]; starts: number[] } {
  const me = (viewer(doc) || null)?.handle ?? "";
  const rows = [...doc.querySelectorAll(ROW)];
  const known = ordered(chat).filter(message => !message.system && !message.row.gone);
  const starts: number[] = [];
  for (let start = known.length - rows.length; start >= 0 && starts.length < 2; start--) {
    if (rows.every((row, index) => fits(row, known[start + index]!, me))) starts.push(start);
  }
  return { rows, known, starts };
}

/** Where the rows stand. When they fit in several places, only a list at its end tells which. */
function standing(doc: Document, chat: Chat): { rows: Element[]; known: Message[]; start: number } | null {
  const { rows, known, starts } = places(doc, chat);
  if (!rows.length || !starts.length) return null;
  if (starts.length > 1 && Math.abs(pane(doc)?.scrollTop ?? 0) > 40) return null;
  return { rows, known, start: starts[0]! };
}

function rowOf(doc: Document, chat: Chat, id: string): Element | null {
  const found = standing(doc, chat);
  if (!found) return null;
  return found.rows[found.known.findIndex(message => message.id === id) - found.start] ?? null;
}

export function rowButton(doc: Document, id: string, name: RegExp): Element {
  const row = exactRow(doc, id);
  const found = row && button(row, name);
  if (!found) throw new Error("The message is not on the page");
  return found;
}

export const composer = (doc: Document) => doc.querySelector<HTMLElement>(EDITOR);
export const written = (doc: Document) => plain(composer(doc)?.innerText ?? "");
export const press = (element: Element) => ({ op: "click" as const, target: locate(element) });
/** The buttons beside a message take no pointer until a mouse is over it, and there is none here. */
export const pressBeside = (element: Element) => ({ ...press(element), force: true });
/** How long the website may take to show the next control of an action. */
export const SOON = { timeoutMs: 4_000 };
const option = (text: string) => ({ op: "click" as const, target: { css: `${DIALOG} [role="button"],${DIALOG} button`, text, exact: true }, ...SOON });
/**
 * An item of a message's menu. Every second time the website opens such a menu without a size, though it works, so it is pressed unseen.
 * The title of its icon doubles its text, so it is found by name. */
const item = (name: string) => ({ op: "click" as const, target: { within: { css: DIALOG }, role: "button", name }, force: true, ...SOON });
/** What the website offers when a chat is muted, by seconds. */
export const MUTES: Record<number, string> = { 3600: "For 1 hour", 28800: "For 8 hours", 86400: "For 24 hours", [-1]: "Until I change it" };
export const SEND = { op: "click" as const, target: { role: "button", name: "Send" }, ...SOON };
export const isSend = (element: Element | null) => !!element && (label(element) || element.textContent?.trim()) === "Send";
/** The website's editors take typing only. What was there is selected first, so the words take its place. */
const write = (css: string, text: string) => [{ op: "press" as const, target: { css }, key: "a", modifiers: ["Control" as const], ...SOON }, { op: "type" as const, target: { css }, text, ...SOON }];
const says = (variables: Json, value: string) => JSON.stringify(variables).includes(JSON.stringify(value).slice(1, -1));

/** Leaves the composer empty and answering nobody, whatever an action that broke off had left there. */
export const reset = (doc: Document) => [button(doc, "Cancel reply"), button(doc, "Cancel edit"), ...doc.querySelectorAll(REMOVE), doc.querySelector(TRAY_TAB) && button(doc, TRAY)].filter(one => one !== null).map(press);

/** Whether pressing Reply now would answer this very message: it is the row's own button, and the box answers nobody else. */
export const answersOnly = (doc: Document, id: string, element: Element | null) => !!element && exactRow(doc, id)?.contains(element) === true && !button(doc, "Cancel reply");

/** The messages that are pinned after a change of that. */
const pinned = ({ data }: Json) => { const now = data?.xig_direct_pin_message ?? data?.xig_direct_unpin_message; return now && Array.isArray(now.pinned_messages) ? list(now.pinned_messages).map(one => one.message_id) : null; };

type Change = "edit" | "unsend" | "pin" | "unpin" | "react";
/** The button that makes the change, once the menu or the question that holds it is open. */
function last(doc: Document, change: Change, emoji = ""): Element | null {
  const word = change === "react" ? emoji : change === "unsend" ? "Unsend" : change === "pin" ? "Pin" : "Unpin";
  for (const dialog of doc.querySelectorAll(DIALOG)) {
    const found = change === "pin" || change === "unpin" ? button(dialog, word)
      : [...dialog.querySelectorAll('[role="button"],button')].find(one => plain(one.textContent ?? "") === plain(word)) ?? null;
    if (found) return found;
  }
  return null;
}

/** The last press of a change that [messageMenu] made ready. Both the row and the open menu or question still have to be about this message. */
function change(kind: Change, question: RegExp, proof: (args: any) => (reply: Json) => boolean, named = (variables: Json, args: any) => says(variables, args.id)): Command<any> {
  return ({ document }: CommandContext, args: Said & { emoji?: string }) => {
    const found = () => {
      const button = owns(document, args.chat) && exactRow(document, args.id) ? last(document, kind, args.emoji) : null;
      return messageOf(button) === args.id ? button : null;
    };
    const element = found();
    if (!element) throw new Error("No menu of this message is open");
    return {
      steps: [{ ...press(element), force: true, ...SOON }],
      guard: (now: Element | null) => {
        if (!now || now !== found()) return false;
        begin({ ...pick(args), question, names: variables => named(variables, args), proof: proof(args) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  };
}

export const chat: Record<string, Command<any>> = {
  sendMessage: ({ document }: CommandContext, args: Call & { chat: string; text: string; who?: string; reply?: string }) => {
    const found = isEmpty(args.chat) ? null : open(document, args.chat);
    if (!owns(document, args.chat, args.who)) throw new Error("The page still shows another chat");
    const text = args.text.trim();
    if (!composer(document)) throw new Error("Instagram shows no message box here");
    const before = [...reset(document), ...(args.reply && found ? [pressBeside(rowButton(document, args.reply, /^Reply to message/))] : [])];
    const steps = [...before, ...write(EDITOR, text), SEND];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        if (!owns(document, args.chat, args.who)) return false;
        if (args.reply && completed === before.length - 1) return answersOnly(document, args.reply, element);
        if (completed < steps.length - 1) return true;
        if (!isSend(element) || written(document) !== plain(text) || !!button(document, "Cancel reply") !== !!args.reply) return false;
        begin({ ...pick(args), question: /^IGDirectTextSendMutation$/, proof: reply => !!reply.data?.xig_direct_text_send_with_slide_messaging_response?.message_id,
          names: variables => plain(variables.text?.sensitive_string_value ?? "") === plain(text) && (!found || chatOf(variables.ig_thread_igid) === found) && (variables.reply_to_message_id ?? "") === (args.reply ?? "") });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  /**
   * Opens what changes one message, without changing it: its menu, the question after it, or the box with its words. It has worked
   * only when the website itself says that the open part is about this message. Anything else is left for Instagram's own page.
   */
  messageMenu: ({ document }: CommandContext, args: Said & { change: Change; emoji?: string }) => {
    open(document, args.chat);
    if (document.querySelector(DIALOG)) throw new Error("Something else is open on the page");
    const { change } = args;
    const first = change === "edit" ? reset(document) : [];
    const more = rowButton(document, args.id, change === "react" ? /^React to message/ : /^See more options for message/);
    return {
      steps: [...first, pressBeside(more), ...(change === "edit" ? [item("Edit")] : change === "unsend" ? [item("Unsend")] : [])],
      guard: (element: Element | null, completed: number) => owns(document, args.chat) && (completed < first.length
        || (completed === first.length ? exactRow(document, args.id)?.contains(element) === true && !button(document, "Cancel edit") : messageOf(element) === args.id)),
      until: () => {
        if (change === "edit" ? !button(document, "Cancel edit") : messageOf(last(document, change, args.emoji)) !== args.id) return false;
        mark(args);
        return true;
      },
      deadlineMs: 7_000,
    };
  },

  /** Needs `messageMenu` to have opened the message's words just before. */
  editMessage: ({ document }: CommandContext, args: Said & { text: string }) => {
    open(document, args.chat);
    const text = args.text.trim();
    const editing = () => owns(document, args.chat) && !!button(document, "Cancel edit");
    if (!editing()) throw new Error("The message is not open for changes");
    const steps = [...write(EDITOR, text), SEND];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        // Once the page stops editing, the same press would send the words as a new message.
        if (!editing()) return false;
        if (completed < steps.length - 1) return true;
        if (!isSend(element) || written(document) !== plain(text)) return false;
        begin({ ...pick(args), question: /^IGDirectEditMessageMutation$/, names: variables => variables.target_message_id === args.id, proof: made(/edit_message/, value => value?.message_id === args.id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  unsendMessage: change("unsend", /UnsendDialog\w*Mutation$/, () => made(/unsend_message$/, value => value === true)),
  pinMessage: change("pin", /IGDPinMessage\w*Mutation$/, ({ id }) => reply => pinned(reply)?.includes(id) === true),
  unpinMessage: change("unpin", /IGDUnpinMessage\w*Mutation$/, ({ id }) => reply => pinned(reply)?.includes(id) === false),
  /** Instagram offers six hearts and faces. Pressing the one that is there already takes it away. */
  setReaction: change("react", /^IGDirectReactionSendMutation$/, () => became("success", true), ({ input }, args) => input?.message_id === args.id && (input.reaction_status === "created") === args.on),

  /** Asks for the words in the reader's language. The website writes them under the message and leaves the message as it was. */
  translateMessage: ({ document }: CommandContext, args: Said) => {
    const found = chatOf(args.chat)?.messages.get(args.id);
    if (!found) throw new Error("The message is not known here");
    // Words that were changed since need a translation of their own, and the website only has the old one until it is loaded anew.
    if (outdated(found)) throw new Error("Only the words before have a translation here");
    const ready = () => translated(found);
    if (ready()) return already(args);
    open(document, args.chat);
    if (document.querySelector(DIALOG)) throw new Error("Something else is open on the page");
    const more = rowButton(document, args.id, /^See more options for message/);
    return {
      steps: [pressBeside(more), item("Translate")],
      guard: (element: Element | null, completed: number) => owns(document, args.chat) && (completed === 0 ? exactRow(document, args.id)?.contains(more) === true : messageOf(element) === args.id),
      // The website may still ask about the words before, and then its page has to be loaded anew.
      until: () => { if (!ready() && !outdated(found)) return false; mark(args, ready()); return true; },
      deadlineMs: 14_000,
    };
  },

  /** Looks for someone to write to, on the page for a new chat. */
  findPeople: (_: CommandContext, args: Call & { query: string }) => {
    const list = `recipients:${args.query}`;
    return { steps: [{ op: "fill", target: { css: 'input[type="text"],input[type="search"],input:not([type])' }, value: args.query }], until: () => replies(list) > 0, deadlineMs: 10_000 };
  },

  /** Brings a message into the page, which keeps only a screen or two of them. */
  showMessage: ({ document }: CommandContext, args: Said) => {
    const found = here(document, args.chat);
    const list = pane(document);
    const any = document.querySelector(ROW);
    if (!any || !found.messages.has(args.id)) throw new Error("The message is not in this chat");
    let moved = 0;
    let lost = false;
    return {
      steps: [{ op: "scroll", target: locate(rowOf(document, found, args.id) ?? any), to: "intoView" }],
      until: () => {
        if (rowOf(document, found, args.id)) { mark(args); return true; }
        if (!list || Date.now() - moved < 250) return false;
        moved = Date.now();
        const now = standing(document, found);
        // Where nothing tells the place, the end of the chat does. The way up starts there.
        if (!now && !lost) { lost = true; if (list.scrollTop < -40) { list.scrollTop = 0; return false; } }
        const newer = now !== null && now.known.findIndex(message => message.id === args.id) >= now.start + now.rows.length;
        list.scrollTop += newer ? 500 : -500;
        return false;
      },
      deadlineMs: 13_000,
    };
  },

  /** Goes back in a chat until the website asks for the page before. Its list grows upwards from 0. */
  loadOlder: ({ document }: CommandContext, args: Call & { chat: string; list: string }) => {
    here(document, args.chat);
    const list = pane(document);
    const first = document.querySelector(ROW);
    if (!list || !first) throw new Error("The chat has no messages on the page");
    const before = replies(args.list);
    let moved = 0;
    let away = false;
    return {
      steps: [{ op: "scroll", target: locate(first), to: "intoView" }],
      until: () => {
        if (replies(args.list) > before) return true;
        if (Date.now() - moved < 500) return false;
        moved = Date.now();
        list.scrollTop = away ? list.scrollTop + 900 : -list.scrollHeight;
        away = !away;
        return false;
      },
      deadlineMs: 13_000,
    };
  },

  /** [seconds] is -1 until it is changed, and 0 takes the mute away. */
  muteChat: ({ document }: CommandContext, args: Call & { chat: string; seconds: number }) => {
    const found = open(document, args.chat);
    const toggle = { css: '[role="switch"]' };
    const time = MUTES[args.seconds];
    const flip = { op: "click" as const, target: toggle, ...SOON };
    const steps = [...details(document), flip, ...(time ? [option(time)] : [])];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        if (!owns(document, args.chat)) return false;
        // The switch only turns over, so it is pressed when it stands the other way and at no other time.
        if (completed === steps.indexOf(flip)) {
          const muted = element?.getAttribute("aria-checked") ?? (element instanceof HTMLInputElement ? `${element.checked}` : "");
          if (muted !== (time ? "false" : "true")) return false;
        }
        if (completed === steps.length - 1) {
          begin({ ...pick(args), question: /MuteToggle\w*Mutation$/, names: variables => chatOf(variables.thread_fbid) === found && Number(variables.mute_seconds) === args.seconds, proof: became("is_muted", args.seconds !== 0) });
        }
        return true;
      },
      // Closed any earlier, the details would drop the change.
      until: () => { const done = settled(args.submissionId); if (done) detailsBack(document)?.click(); return done; },
      deadlineMs: 14_000,
    };
  },

  /** Shares a note. [note] is the one it takes the place of, which has to be the one the reader was shown, or "" when they have none. */
  saveNote: ({ document }: CommandContext, args: Call & { text: string; close: boolean; note: string }) => {
    const tile = noteTile(document, args.note);
    if (!tile) throw new Error("This note is not on the page");
    const text = args.text.trim();
    const box = '[role="textbox"][contenteditable="true"],textarea';
    const change = args.note ? 1 : 0;
    const steps = [press(tile), ...(change ? [{ op: "click" as const, target: { css: '[role="button"],button', text: "Leave a new note", exact: true }, ...SOON }] : []),
      ...write(box, text),
      ...(args.close ? [{ op: "click" as const, target: { css: '[role="button"]', text: AUDIENCE.all, exact: true }, ...SOON }, { op: "click" as const, target: { css: `${DIALOG} input[type="radio"][aria-label="1"]` }, ...SOON }] : []),
      { op: "click" as const, target: { css: '[role="button"]', text: "Share", exact: true }, ...SOON }];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        if ((ownNote()?.key ?? "") !== args.note) return false;
        if (completed === 0) return element === noteTile(document, args.note);
        if (completed < steps.length - 1) return completed !== change || !change || noteOf(element) === args.note;
        const shown = document.querySelector<HTMLElement>(box);
        if (plain(shown instanceof HTMLTextAreaElement ? shown.value : shown?.innerText ?? "") !== plain(text)) return false;
        // Choosing an audience closes its dialog, and the button then names the choice. Nothing else may be named there.
        const named = [...document.querySelectorAll('[role="button"],button')].map(button => button.textContent?.trim() ?? "").filter(word => /^Shared? with /i.test(word));
        if (named.length !== 1 || !(args.close ? AUDIENCE.close.test(named[0]!) : named[0] === AUDIENCE.all)) return false;
        begin({ ...pick(args), question: /CreateInboxTrayItem\w*Mutation$/, proof: reply => !!reply.data?.xdt_create_inbox_tray_item?.inbox_tray_item,
          names: ({ input }) => plain(input?.additional_params?.note_create_params?.text ?? "") === plain(text) && Number(input?.audience) === (args.close ? 1 : 0) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  /** Opens the reader's own note, without changing it. It has worked only when the open part is about this very note. */
  noteMenu: ({ document }: CommandContext, args: Call & { note: string }) => {
    const tile = noteTile(document, args.note);
    if (!args.note || !tile || document.querySelector(DIALOG)) throw new Error("This note is not on the page");
    return {
      steps: [press(tile)],
      guard: (element: Element | null) => element === noteTile(document, args.note),
      until: () => { if (noteOf(button(document, "Delete note")) !== args.note) return false; mark(args); return true; },
      deadlineMs: 6_000,
    };
  },

  /** Needs `noteMenu` to have opened this note just before. */
  deleteNote: ({ document }: CommandContext, args: Call & { note: string }) => {
    const found = () => { const element = button(document, "Delete note"); return args.note && ownNote()?.key === args.note && noteOf(element) === args.note ? element : null; };
    const element = found();
    if (!element) throw new Error("This note is not open on the page");
    return {
      steps: [press(element)],
      guard: (now: Element | null) => {
        if (!now || now !== found()) return false;
        // Instagram answers with nothing in place of the note.
        begin({ ...pick(args), question: /DeleteInboxTrayItem\w*Mutation$/, names: variables => variables.inbox_tray_item_id === args.note, proof: reply => reply.data?.xdt_delete_inbox_tray_item === null });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },
};

/** What the button under a note says about who sees it. */
const AUDIENCE = { all: "Shared with followers you follow back", close: /^Shared with (?:your )?close friends$/i };
/** The one note that a part of the page is about, going by what the website itself keeps for it. */
const noteOf = (element: Element | null) => { const keys = noteKeys().filter(key => /^\w+$/.test(key)); return keys.length ? keptNumber(element, new RegExp(`^(?:${keys.join("|")})$`)) : ""; };

/** The viewer's own tile above the list, while it holds [note]. Without a note it says so in words, and there is no other like it. */
function noteTile(doc: Document, note: string): Element | null {
  if ((ownNote()?.key ?? "") !== note) return null;
  const found = [...doc.querySelectorAll('li [role="button"]')].filter(element => note ? noteOf(element) === note : (element.textContent ?? "").replace(/\s+/g, "").endsWith("Yournote"));
  return found.length === 1 ? found[0]! : null;
}
