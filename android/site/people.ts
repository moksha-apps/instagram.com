import type { Command, CommandContext } from "@moksha/page";
import { followButton, isHolder, locate, mentions } from "./dom.ts";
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
        begin({ ...pick(args), question: /[^n]FollowMutation$/, names: variables => mentions(variables, args.id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  /** Types into Instagram's own search field. */
  search: (_: CommandContext, args: Call & { query: string }) => {
    const list = `search:${args.query}`;
    if (replies(list) > 0) return { satisfied: true };
    return { steps: [{ op: "fill", target: { css: 'input[type="search"],input[placeholder="Search"]' }, value: args.query }], until: () => replies(list) > 0, deadlineMs: 10_000 };
  },

  /** Takes one name off the recent searches, with the cross in its row. */
  forgetRecent: ({ document }: CommandContext, args: Call & { id: string; handle: string }) => {
    const name = [...document.querySelectorAll(`a[href="/${CSS.escape(args.handle)}/"]`)].at(-1);
    let row: Element | null | undefined = name;
    while (row && !row.querySelector('[aria-label="Close"]')) row = row.parentElement;
    const cross = row?.querySelector('[aria-label="Close"]')?.closest('[role="button"],button');
    if (!cross || row!.querySelectorAll('[aria-label="Close"]').length !== 1) throw new Error("The name is not on the page");
    return {
      steps: [{ op: "click", target: locate(cross) }],
      guard: () => {
        begin({ ...pick(args), question: /DismissItemMutation$/, names: variables => JSON.stringify(variables).includes(args.id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 10_000,
    };
  },
};
