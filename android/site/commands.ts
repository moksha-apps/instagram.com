import type { Command, CommandContext } from "@moksha/page";
import { control, locate, scroller, type Button } from "./dom.ts";
import { begin, settled } from "./evidence.ts";
import { replies } from "./store.ts";

/** Fields the host adds to every command. */
interface Call { target: string; submissionId: string; attemptId: string }
const pick = ({ target, submissionId, attemptId }: Call) => ({ target, submissionId, attemptId });

interface Toggle extends Call { id: string; code: string; on: boolean }

/** Presses one button of one post, and records the attempt only at the moment of the press. */
function toggle(button: Button, on: RegExp, off: RegExp): Command<Toggle> {
  return ({ document }: CommandContext, args: Toggle) => {
    const found = control(document, args.code, button);
    if (!found) throw new Error("The post is not on the page");
    if (found.on === args.on) return { satisfied: true };
    return {
      steps: [{ op: "click", target: locate(document, found.element) }],
      guard: (element: Element | null) => {
        const now = control(document, args.code, button);
        if (!element || now?.element !== element || now.on === args.on) return false;
        begin({ ...pick(args), question: args.on ? on : off, names: variables => JSON.stringify(variables).includes(args.id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  };
}

export const commands: Record<string, Command<any>> = {
  setLiked: toggle("like", /LikeMutation$/, /UnlikeMutation$/),
  setSaved: toggle("save", /SaveMutation$|SavePostMutation$/, /UnsaveMutation$|UnsavePostMutation$/),
  setReposted: toggle("repost", /CreateMediaRepostMutation$/, /DeleteMediaRepost\w*Mutation$/),

  /** Reads nothing by itself. Its evidence says what the button of a post shows. */
  look: () => ({ satisfied: true }),

  /**
   * Lets the website ask for its own next batch, by reaching the end of its list. The website watches a marker there,
   * and misses it when the list was already at its end. So the list is moved off its end and back until it answers.
   */
  loadMore: ({ document }: CommandContext, args: Call & { list: string }) => {
    const before = replies(args.list);
    let nudged = Date.now();
    let away = false;
    return {
      steps: [{ op: "scroll", to: "end" }],
      until: () => {
        if (replies(args.list) > before) return true;
        const list = scroller(document);
        if (away) { list.scrollTop = list.scrollHeight; away = false; }
        else if (Date.now() - nudged > 1_000) { list.scrollTop = Math.max(0, list.scrollTop - 1_200); nudged = Date.now(); away = true; }
        return false;
      },
      deadlineMs: 13_000,
    };
  },
};
