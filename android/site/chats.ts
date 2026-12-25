import type { Command, CommandContext, Step } from "@moksha/page";
import { locate } from "./dom.ts";
import { MUTES, SOON } from "./chat.ts";
import { allChats, chatOf, type Chat } from "./direct.ts";
import { already, begin, mark, pick, settled, type Call } from "./evidence.ts";
import { list, text, type Json } from "./values.ts";

/* What the menu of a chat in the inbox can do, on the second page. The phone layout opens the chat for it, which tells the others it was read. */

type Kind = "pin" | "unpin" | "unread" | "mute" | "unmute" | "delete";
interface Wish extends Call { chat: string; kind: Kind; seconds?: number }

const ROWS = '[role="button"]:has(span[title])';
const MENU = '[role="dialog"]';
const item = (css: string, words?: string): Step => ({ op: "click", target: { css: `${MENU} ${css}`, ...(words ? { text: words, exact: true } : {}) }, ...SOON });
const choice = (words: string) => item('[role="button"]', words);

const WAYS: Record<Kind, { steps: (seconds: number) => Step[]; question: RegExp }> = {
  pin: { steps: () => [choice("Pin")], question: /PinThread\w*Mutation$/ },
  unpin: { steps: () => [choice("Unpin")], question: /UnpinThread\w*Mutation$/ },
  unread: { steps: () => [item('[role="button"]:has(svg[aria-label="Mark thread unread"])')], question: /MarkUnread\w*Mutation$/ },
  mute: { steps: seconds => [choice("Mute"), choice(MUTES[seconds]!)], question: /mute\w*Mutation$/i },
  unmute: { steps: () => [choice("Unmute")], question: /mute\w*Mutation$/i },
  delete: { steps: () => [choice("Delete"), item("button", "Delete")], question: /Delete\w*Mutation$/ },
};

/** What the website calls a chat in its list. */
const title = ({ head }: Chat) => text(head.title, 200) || list(head.users).map((one: Json) => one.nick || one.name || one.handle).join(", ");
const rows = (doc: Document) => [...doc.querySelectorAll<HTMLElement>(ROWS)];
const called = (row: Element) => row.querySelector("span[title]")!.getAttribute("title")!.trim();

/** The row of a chat. Rows carry only a title, so one that two chats share says nothing. */
function rowOf(doc: Document, chat: Chat): HTMLElement | null {
  const name = title(chat).trim();
  if (!name || allChats().filter(other => title(other).trim() === name).length !== 1) return null;
  const found = rows(doc).filter(row => called(row) === name);
  return found.length === 1 ? found[0]! : null;
}

function known(name: string): Chat {
  const chat = chatOf(name);
  if (!chat) throw new Error("The chat is not known here yet");
  return chat;
}

export const deskChats: Record<string, Command<any>> = {
  /** Has the list go on until the row of [chat] is there. */
  deskFind: ({ document }: CommandContext, args: Call & { chat: string }) => {
    const chat = chatOf(args.chat);
    if (chat && rowOf(document, chat)) return already(args);
    const last = rows(document).at(-1);
    if (!last) throw new Error("The list is not on the page");
    const before = allChats().length;
    return { steps: [{ op: "scroll", target: locate(last), to: "intoView" }], until: () => { if (allChats().length === before) return false; mark(args); return true; }, deadlineMs: 5_000 };
  },

  deskChat: ({ document }: CommandContext, args: Wish) => {
    const chat = known(args.chat);
    const row = rowOf(document, chat);
    if (!row) throw new Error("The chat is not in the list, or not alone with its name");
    if (document.querySelector(MENU)) throw new Error("Something else is open on the page");
    const way = WAYS[args.kind];
    // A row the pointer never left shows no button again.
    const steps: Step[] = [{ op: "unhover" }, { op: "hover", target: locate(row) }, { op: "click", target: { css: '[role="button"][aria-haspopup="dialog"]:has(svg[aria-label="More options"])' }, ...SOON }, ...way.steps(args.seconds ?? 0)];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        // The menu has no name of its own, so it has to come from this row.
        if ((completed === 1 || completed === 2) && (!row.isConnected || rowOf(document, chat) !== row || !row.contains(element))) return false;
        if (completed === steps.length - 1) begin({ ...pick(args), question: way.question, names: variables => chatOf(variables.thread_fbid) === chat });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 16_000,
    };
  },
};
