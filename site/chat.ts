import type { Command, CommandContext, Step } from "@moksha/page";
import { chatOf, emptyAt, ordered, others, outdated, translated, type Chat, type Message } from "./direct.ts";
import { keptNumber, locate, sole } from "./dom.ts";
import { already, begin, mark, pick, settled, type Call } from "./evidence.ts";
import { viewer } from "./identity.ts";
import { info, replies } from "./store.ts";
import { list, text, type Json } from "./values.ts";

const ROW = '[role="group"]:has([role="article"][aria-roledescription="message"])';
const EDITOR = '[role="textbox"][data-lexical-editor="true"]';
const DIALOG = '[role="dialog"]';

interface Said extends Call { chat: string; id: string }

/** Only destination fields count. A person can type an ID into the message itself. */
function addresses(variables: Json, thread: Chat | undefined, chat: string, person?: string): boolean {
  const keys = [variables, variables.metadata, variables.input, variables.send_data].flatMap(part => {
    if (!part) return [];
    return [part.thread_fbid, part.thread_id, part.ig_thread_igid, part.thread_key]
      .filter(key => key != null && key !== "" && String(key) !== "0");
  });
  if (thread) return keys.length > 0 && keys.every(key => chatOf(key) === thread);
  if (!person) return false;
  const recipients = [variables, variables.metadata, variables.input, variables.send_data].flatMap(part => {
    if (!part) return [];
    return [part.recipient_id, part.recipient_ids, part.recipient_fbid, part.recipient_eimu_id, part.recipient_igid]
      .flat().filter(key => key != null && key !== "");
  });
  const matches = (key: unknown) => String(key) === chat || String(key) === person;
  return (keys.length > 0 || recipients.length > 0) && keys.every(matches) && recipients.every(matches);
}

/** The chat whose address the page is at. */
export function here(doc: Document, name: string): Chat {
  const chat = chatOf(name);
  if (!chat || chatOf(/^\/direct\/t\/(\d+)\//.exec(doc.location.pathname)?.[1]) !== chat) throw new Error("The chat is not on the page");
  return chat;
}

/**
 * Whether the message box on the page is this chat’s. The address changes a moment before the page does, and until then the
 * box still belongs to the chat before. The bar above the box names the people in it.
 */
function owns(doc: Document, name: string): boolean {
  const chat = chatOf(name);
  const at = /^\/direct\/t\/(\d+)\//.exec(doc.location.pathname)?.[1];
  if (!chat || chatOf(at) !== chat) return false;
  let bar = button(doc, "Conversation information");
  if (!bar || !doc.querySelector(EDITOR)) return false;
  while (bar.parentElement && !bar.parentElement.querySelector(EDITOR) && !bar.parentElement.querySelector(ROW)) bar = bar.parentElement;
  const users = list(chat.head.users);
  const links = [...bar.querySelectorAll("a[href]")].map(link => link.getAttribute("href")!.toLowerCase());
  if (!chat.head.group && !alone(doc, chat)) {
    const handle = text(users[0]?.handle, 60);
    return users.length === 1 && !!handle && links.includes(`/${handle.toLowerCase()}/`);
  }
  // Only a chat with one other person has a link in its bar, to that person.
  if (links.some(link => /^\/[\w.]+\/$/.test(link)) || !named(doc, bar, chat)) return false;
  // Two groups, or a group and a person, can be called the same. Only their messages tell them apart then.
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

/** The chat whose message box is on the page. Whatever opens a menu there needs this and not only the address. */
export function open(doc: Document, name: string): Chat {
  const chat = here(doc, name);
  if (!owns(doc, name)) throw new Error("The page still shows another chat");
  return chat;
}

const label = (element: Element) => element.getAttribute("aria-label") ?? element.querySelector("svg[aria-label]")?.getAttribute("aria-label") ?? "";
/** The one button of this [name]. With two of them nothing says which is meant, so there is none. */
const button = (root: ParentNode, name: string | RegExp) => sole([...root.querySelectorAll('[role="button"],button')].filter(element => {
  const said = label(element) || (element.textContent?.trim() ?? "");
  return typeof name === "string" ? said === name : name.test(said);
}));

const plain = (words: string) => words.replace(/[\s\ufe0f]+/g, "");

/** The details of a chat cover it. They have a Back of their own, over the chat's, which would leave the chat. */
export function detailsBack(doc: Document) {
  if (!doc.querySelector('[role="switch"]')) return null;
  return sole([...doc.querySelectorAll<HTMLElement>('[role="button"]:has([aria-label="Back"])')].filter(element => {
    const at = element.getBoundingClientRect();
    return at.width > 0 && element.contains(doc.elementFromPoint(at.x + at.width / 2, at.y + at.height / 2));
  }));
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

/** The one row that carries this message's own number. Only the menu of this row may be opened. */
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

function rowButton(doc: Document, id: string, name: RegExp): Element {
  const row = exactRow(doc, id);
  const found = row && button(row, name);
  if (!found) throw new Error("The message is not on the page");
  return found;
}

const press = (element: Element) => ({ op: "click" as const, target: locate(element) });
/** The buttons beside a message take no pointer until a mouse is over it, and there is none here. */
const pressBeside = (element: Element) => ({ ...press(element), force: true });
/** How long the website may take to show the next control of an action. */
export const SOON = { timeoutMs: 4_000 };
/**
 * An item of a message's menu. Every second time the website opens such a menu without a size, though it works, so it is pressed unseen.
 * The title of its icon doubles its text, so it is found by name. */
const item = (name: string) => ({ op: "click" as const, target: { within: { css: DIALOG }, role: "button", name, strict: true }, force: true, ...SOON });
export const chat: Record<string, Command<any>> = {
  setReaction: ({ document: doc }: CommandContext, args: Said & { emoji: string; on: boolean }) => {
    const thread = open(doc, args.chat);
    const row = exactRow(doc, args.id);
    const face = plain(args.emoji);
    const matches = (node: Element) => plain(node.textContent ?? "") === face;
    if (!row || !thread.messages.has(args.id) || args.target !== `reaction ${args.chat} ${args.id}` ||
        !["❤", "😂", "😮", "😢", "😡", "👍"].includes(face) || doc.querySelector(DIALOG))
      throw new Error("No unique message");
    const opener = args.on ? rowButton(doc, args.id, /^React to message/) :
      sole([...row.querySelectorAll('[role="button"]')].filter(matches));
    if (!opener) throw new Error("No reaction on this message");
    const trigger = args.on ? args.emoji : "Select to remove";
    let sent = false;
    return {
      steps: [pressBeside(opener), { op: "click", target: { css: DIALOG + ' [role="button"]',
        text: trigger, exact: args.on, strict: true }, ...SOON }],
      guard: (el: Element | null, done: number) => {
        if (sent || !el || !owns(doc, args.chat) || exactRow(doc, args.id) !== row) return false;
        if (!done) return el === opener && row.contains(el) && !doc.querySelector(DIALOG);
        const dialog = sole(doc.querySelectorAll(DIALOG));
        if (!dialog?.contains(el) || (args.on ? !matches(el) : !plain(el.textContent ?? "").endsWith("Selecttoremove" + face))) return false;
        const id = messageOf(el);
        if (id && id !== args.id) return false;
        sent = true;
        begin({ ...pick(args), question: /^IGDirectReactionSendMutation$/,
          names: v => v.input?.message_id === args.id && (v.input.reaction_status === "created") === args.on,
          proof: r => Object.values(r.data ?? {}).some((v: any) => v?.success === true) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 10_000,
    };
  },

  /** Type into one empty editor. Recheck the conversation at every step,
   * including after Instagram replaces controls to show Send. */
  sendMessage: ({ document: doc }: CommandContext, args: Call & { chat: string; text: string; reply?: string; handle?: string; person?: string; tag?: string }) => {
    const thread = chatOf(args.chat);
    const text = args.text.trim();
    const editor = () => sole(doc.querySelectorAll<HTMLElement>(EDITOR));
    const destination = () => {
      if (thread) {
        if (chatOf(args.chat) !== thread || !owns(doc, args.chat) || thread.folder !== "inbox") return false;
        if (!args.person) return true;
        const users = list(thread.head.users);
        const peer = users.length === 1 ? users[0] : null;
        return !thread.head.group && peer?.id === args.person && peer.handle === args.handle;
      }
      if (!args.person || !args.handle || args.reply || !emptyAt(args.chat) ||
          doc.location.pathname !== `/direct/t/${args.chat}/` || doc.querySelector(ROW)) return false;
      // Before a first message there is no info button. The empty chat
      // links to the peer both in its header and above the message box.
      let pane: Element | null = editor()?.parentElement ?? null;
      while (pane && !pane.querySelector('a[href] svg[aria-label="Back"]')) pane = pane.parentElement;
      if (!pane || pane === doc.body || pane === doc.documentElement) return false;
      const links = [...pane.querySelectorAll("a[href]")].map(link => link.getAttribute("href")!).filter(href => /^\/[\w.]+\/$/.test(href));
      return links.length === 2 && links.every(href => href === `/${args.handle}/`);
    };
    const ready = () => destination() &&
      !doc.querySelector('[role="dialog"],[aria-label="Remove attachment"],[aria-label="Cancel edit"]') &&
      editor()?.isContentEditable && !editor()?.closest('[aria-disabled="true"],[aria-hidden="true"]');
    const replying = () => !!button(doc, "Cancel reply");
    const written = () => editor()?.innerText.trim().replace(/\r\n/g, "\n");
    if (!text || args.target !== `message ${args.chat}` || !ready() || replying() || written() !== "" || button(doc, "Send"))
      throw new Error("No empty message field in this chat");
    const reply = args.reply && thread?.messages.has(args.reply) ? exactRow(doc, args.reply) : null;
    const pressReply = reply && button(reply, /^Reply to message/);
    if (args.reply && !pressReply) throw new Error("No exact message to answer");
    const first = pressReply ? [pressBeside(pressReply)] : [];
    let sent = false;
    return {
      steps: [...first, { op: "type", target: { css: EDITOR, strict: true }, text, ...SOON },
        { op: "click", target: { css: '[role="button"],button', text: "Send", exact: true, strict: true }, ...SOON }],
      guard: (element: Element | null, completed: number) => {
        if (sent || !ready() || !element) return false;
        if (completed < first.length) return element === pressReply && !replying() && written() === "" &&
          exactRow(doc, args.reply!) === reply;
        if (replying() !== !!args.reply) return false;
        if (completed === first.length) return element === editor() && written() === "";
        if (written() !== text || element !== button(doc, "Send")) return false;
        sent = true;
        begin({ ...pick(args), question: /^IGDirectTextSendMutation$/,
          names: v => addresses(v, thread, args.chat, args.person) &&
            v.text?.sensitive_string_value === text && (v.reply_to_message_id ?? "") === (args.reply ?? ""),
          proof: r => {
            const message = r.data?.xig_direct_text_send_with_slide_messaging_response?.message_id;
            if (typeof message !== "string" || !message || message.length > 200) return false;
            // A receipt can precede the live row, especially for a new conversation.
            if (args.tag) info(`sent:${args.chat}`, { tag: args.tag, message });
            return true;
          } });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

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

  /** Only the Direct composer has queryBox and the New message heading. */
  findPeople: ({ document: doc }: CommandContext, args: Call & { query: string }) => {
    const list = `recipients:${args.query}`;
    const before = replies(list);
    if (before > 0) return { satisfied: true };
    const css = 'input[name="queryBox"][placeholder="Search..."]';
    return { steps: [{ op: "fill", target: { css, strict: true }, value: args.query, ...SOON }],
      guard: (el: Element | null) => !!el && args.target === `more ${list}` && doc.location.pathname === "/direct/new/" &&
        sole(doc.querySelectorAll(css)) === el && !el.closest('[aria-hidden="true"],[disabled],[readonly]'),
      until: () => replies(list) > before, deadlineMs: 8_000 };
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

};
