import type { Command, CommandContext } from "@moksha/page";
import { SEARCH, searchField } from "./dom.ts";
import type { Call } from "./evidence.ts";
import { replies } from "./store.ts";

export const people: Record<string, Command<any>> = {
  /** Types into Instagram's own search field. */
  search: ({ document }: CommandContext, args: Call & { query: string }) => {
    const list = `search:${args.query}`;
    if (replies(list) > 0) return { satisfied: true };
    return { steps: [{ op: "fill", target: { css: SEARCH }, value: args.query }], guard: searchField(document, /^\/explore\/search\/?$/), until: () => replies(list) > 0, deadlineMs: 10_000 };
  },
};
