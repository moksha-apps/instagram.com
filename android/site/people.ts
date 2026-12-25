import type { Command, CommandContext } from "@moksha/page";
import { followButton, isHolder, locate, mentions } from "./dom.ts";
import { begin, pick, settled, type Call } from "./evidence.ts";
import { isListed, replies } from "./store.ts";

export const people: Record<string, Command<any>> = {
  /** Follows or unfollows the person whose profile the page shows. Unfollow sits in the sheet behind Following. */
  setFollowed: ({ document }: CommandContext, args: Call & { id: string; handle: string; on: boolean }) => {
    const found = followButton(document, args.handle);
    if (!found || !isHolder(args.handle, args.id)) throw new Error("The profile is not on the page");
    if (found.on === args.on) return { satisfied: true };
    const press = { op: "click" as const, target: locate(found.element) };
    return {
      steps: args.on ? [press] : [press, { op: "click", target: { css: '[role="button"],button', text: "Unfollow", exact: true, nth: -1 } }],
      guard: (element: Element | null, completed: number) => {
        if (!isHolder(args.handle, args.id)) return false;
        if (completed === 0) {
          const now = followButton(document, args.handle);
          if (!element || now?.element !== element || now.on === args.on) return false;
          if (!args.on) return true;
        }
        begin({ ...pick(args), question: args.on ? /[^n]FollowMutation$/ : /UnfollowMutation$/, names: variables => mentions(variables, args.id) });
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
    const find = () => {
      if (!isListed("recent", args.handle, args.id)) return null;
      let row: Element | null | undefined = [...document.querySelectorAll(`a[href="/${CSS.escape(args.handle)}/"]`)].at(-1);
      while (row && !row.querySelector('[aria-label="Close"]')) row = row.parentElement;
      const crosses = row?.querySelectorAll('[aria-label="Close"]') ?? [];
      return crosses.length === 1 ? crosses[0]!.closest('[role="button"],button') : null;
    };
    const cross = find();
    if (!cross) throw new Error("The name is not on the page");
    return {
      steps: [{ op: "click", target: locate(cross) }],
      guard: (element: Element | null) => {
        if (!element || find() !== element) return false;
        begin({ ...pick(args), question: /DismissItemMutation$/, names: variables => JSON.stringify(variables).includes(args.id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 10_000,
    };
  },
};
