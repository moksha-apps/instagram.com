import type { Command, CommandContext } from "@moksha/page";
import { followed } from "./bonds.ts";
import { followButton, isHolder, locate, mentions, onlyField } from "./dom.ts";
import { begin, pick, settled, type Call } from "./evidence.ts";
import { replies } from "./store.ts";

export const people: Record<string, Command<any>> = {
  /** Follows the person whose profile the page shows. Unfollow sits in a panel, see `openTie`. */
  setFollowed: ({ document }: CommandContext, args: Call & { id: string; handle: string }) => {
    const found = followButton(document, args.handle);
    if (!found || !isHolder(args.handle, args.id)) throw new Error("The profile is not on the page");
    if (found.on) return { satisfied: true };
    return {
      steps: [{ op: "click", target: locate(found.element) }],
      guard: (element: Element | null) => {
        const now = followButton(document, args.handle);
        if (!isHolder(args.handle, args.id) || !element || now?.element !== element || now.on) return false;
        begin({ ...pick(args), question: /[^n]FollowMutation$/, names: variables => mentions(variables, args.id), proof: followed(true) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  /** Types into Instagram's own search field. */
  search: ({ document }: CommandContext, args: Call & { query: string }) => {
    const list = `search:${args.query}`;
    if (replies(list) > 0) return { satisfied: true };
    const field = 'input[type="search"],input[placeholder="Search"]';
    return { steps: [{ op: "fill", target: { css: field }, value: args.query }], guard: onlyField(document, /^\/explore\/search\/?$/, field), until: () => replies(list) > 0, deadlineMs: 10_000 };
  },
};
