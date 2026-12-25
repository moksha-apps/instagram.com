import type { Command, CommandContext, Step } from "@moksha/page";
import { codeOf } from "./dom.ts";
import { begin, made, mark, names, pick, settled, typed, type Call } from "./evidence.ts";
import type { Json } from "./values.ts";

/** What the reader can do with a post of their own. Instagram has it in the menu on the post's own page. */
interface Own extends Call { id: string; code: string; on: boolean }

const ROWS = '[role="dialog"] [role="button"]';
const MORE = { css: 'main [role="button"]:has(svg[aria-label="More options"])', nth: 0 };

const said = (element: Element | null) => element?.textContent?.trim() ?? "";
const shown = (doc: Document, words: RegExp) => [...doc.querySelectorAll(ROWS)].some(row => words.test(said(row)));
/** A second press on the dots would open a second menu. */
const open = (doc: Document): Step[] => shown(doc, /^Delete$/) ? [] : [{ op: "click", target: MORE, timeoutMs: 8_000 }];

/** The words on a row, the question it asks, and what the answer has to say. */
interface Turn { row: string; question: RegExp; proof: (id: string) => (reply: Json) => boolean }
/** Instagram answers the same to hiding the count and to showing it. */
const counted = () => made(/like_and_view_counts_visibility$/, typed("XDTUpdateLikeAndViewCountsVisibilityResponse"));
const closed = (on: boolean) => (id: string) => made(on ? /disable_comments$/ : /enable_comments$/, value => names(id)(value) && (value.media?.comments_disabled === true) === on);

/** One row of the menu that turns something [on] and off, with a different word for each. */
function turn(on: Turn, off: Turn): Command<Own> {
  return ({ document }: CommandContext, args: Own) => {
    const [wanted, other] = args.on ? [on, off] : [off, on];
    const words = new RegExp(`^${wanted.row}`);
    // The other row says that the post is already as wanted.
    const already = shown(document, new RegExp(`^${other.row}`));
    return {
      steps: already ? [{ op: "scroll", target: { css: '[role="dialog"]' }, to: "intoView" } as Step]
        : [...open(document), { op: "click", target: { css: ROWS, text: wanted.row }, timeoutMs: 6_000 }],
      guard: (element: Element | null) => {
        if (already) { mark(args); return true; }
        if (codeOf(document.location.pathname) !== args.code) return false;
        if (!element?.closest('[role="dialog"]')) return true;
        if (!words.test(said(element))) return false;
        begin({ ...pick(args), question: wanted.question, names: variables => JSON.stringify(variables).includes(args.id), proof: wanted.proof(args.id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  };
}

export const own: Record<string, Command<any>> = {
  /** Hides from others how many like the post. */
  ownQuiet: turn({ row: "Hide like", question: /ToggleViewLikeCount\w*Mutation$/, proof: counted }, { row: "Unhide like", question: /ToggleViewLikeCount\w*Mutation$/, proof: counted }),
  ownClosed: turn({ row: "Turn off commenting", question: /CommentingDisableMutation$/, proof: closed(true) }, { row: "Turn on commenting", question: /CommentingEnableMutation$/, proof: closed(false) }),

  /** The website asks once more, and only that second press deletes. It then goes to the profile, which may end this command unheard. */
  ownDelete: ({ document }: CommandContext, args: Call & { id: string; code: string }) => ({
    steps: [
      ...open(document),
      { op: "click" as const, target: { css: ROWS, text: "Delete", exact: true }, timeoutMs: 6_000 },
      { op: "click" as const, target: { css: '[role="dialog"] button', text: "Delete", exact: true }, timeoutMs: 6_000 },
    ],
    guard: (element: Element | null) => {
      if (codeOf(document.location.pathname) !== args.code) return false;
      if (element?.tagName === "BUTTON" && said(element) === "Delete") begin({
        ...pick(args), question: new RegExp(`/web/create/${args.id}_\\d+/delete/`), names: () => true, proof: reply => reply.payload?.did_delete === true || reply.did_delete === true,
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  }),
};
