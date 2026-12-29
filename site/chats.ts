import type { Command, CommandContext, Step } from "@moksha/page";
import { kept, locate, sole } from "./dom.ts";
import { MUTES, SOON } from "./chat.ts";
import { chatOf, type Chat } from "./direct.ts";
import { already, became, begin, made, mark, pick, settled, type Call } from "./evidence.ts";
import type { Json } from "./values.ts";

/* What the menu of a chat in the inbox can do, on the second page. The phone layout opens the chat for it, which tells the others it was read. */

type Kind = "pin" | "unpin" | "unread" | "mute" | "unmute" | "delete";
interface Wish extends Call { chat: string; kind: Kind; seconds?: number }

const ROWS = '[role="button"]:has(span[title])';
const MENU = '[role="dialog"]';
const item = (css: string, words?: string): Step => ({ op: "click", target: { css: `${MENU} ${css}`, ...(words ? { text: words, exact: true } : {}), strict: true }, ...SOON });
const choice = (words: string) => item('[role="button"]', words);

const WAYS: Record<Kind, { steps: (seconds: number) => Step[]; question: RegExp; proof: (is: (thread: unknown) => boolean) => (reply: Json) => boolean }> = {
  pin: { steps: () => [choice("Pin")], question: /PinThread\w*Mutation$/, proof: () => became("is_pin", true) },
  unpin: { steps: () => [choice("Unpin")], question: /UnpinThread\w*Mutation$/, proof: () => became("is_pin", false) },
  unread: { steps: () => [item('[role="button"]:has(svg[aria-label="Mark thread unread"])')], question: /MarkUnread\w*Mutation$/, proof: () => became("marked_as_unread", true) },
  mute: { steps: seconds => [choice("Mute"), choice(MUTES[seconds]!)], question: /mute\w*Mutation$/i, proof: () => became("is_muted", true) },
  unmute: { steps: () => [choice("Unmute")], question: /mute\w*Mutation$/i, proof: () => became("is_muted", false) },
  delete: { steps: () => [choice("Delete"), item("button", "Delete")], question: /Delete\w*Mutation$/, proof: is => made(/hide_thread$/, value => is(value?.id)) },
};

const rows = (doc: Document) => [...doc.querySelectorAll<HTMLElement>(ROWS)];
/** The chat that a row, its menu, or a question asked from there is about. Names say nothing: two chats can share one, and one that was changed elsewhere still shows here. */
const threadOf = (element: Element | null) => kept(element, props => props.threadFbidForSelection || props.threadFbid || /^XFBIGDirectViewerThread:(\d+)$/.exec(props.threadRef?.__id ?? "")?.[1]);
const rowOf = (doc: Document, chat: Chat) => sole(rows(doc).filter(row => chatOf(threadOf(row)) === chat));

export const deskChats: Record<string, Command<any>> = {
  /** Has the list go on until the row of [chat] is there. */
  deskFind: ({ document }: CommandContext, args: Call & { chat: string }) => {
    const there = () => { const chat = chatOf(args.chat); return !!chat && !!rowOf(document, chat); };
    if (there()) return already(args);
    const last = rows(document).at(-1);
    if (!last) throw new Error("The list is not on the page");
    return { steps: [{ op: "scroll", target: locate(last), to: "intoView" }], until: () => {
      // More rows are no answer yet. The applet asks again, and the next try goes on from the new end.
      const found = there();
      if (!found && rows(document).at(-1) === last) return false;
      mark(args, found);
      return true;
    }, deadlineMs: 5_000 };
  },

  deskChat: ({ document }: CommandContext, args: Wish) => {
    const chat = chatOf(args.chat);
    const row = chat && rowOf(document, chat);
    if (!row) throw new Error("The chat is not in the list");
    const thread = threadOf(row);
    if (document.querySelector(MENU)) throw new Error("Something else is open on the page");
    const way = WAYS[args.kind];
    // A row the pointer never left shows no button again.
    const steps: Step[] = [{ op: "unhover" }, { op: "hover", target: locate(row) }, { op: "click", target: { css: '[role="button"][aria-haspopup="dialog"]:has(svg[aria-label="More options"])', strict: true }, ...SOON }, ...way.steps(args.seconds ?? 0)];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        // The row, the menu and the question after it each say which chat they are about.
        if (completed > 0 && threadOf(element) !== thread || completed < 3 && completed > 0 && !row.contains(element)) return false;
        if (completed === steps.length - 1) begin({ ...pick(args), question: way.question, proof: way.proof(id => id === thread || chatOf(id) === chat),
          names: variables => chatOf(variables.thread_fbid) === chat && (!/^(un)?mute$/.test(args.kind) || Number(variables.mute_seconds) === (args.seconds ?? 0)) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 16_000,
    };
  },
};
