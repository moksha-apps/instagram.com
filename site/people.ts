import type { Command, CommandContext } from "@moksha/page";
import { change } from "./changes.ts";
import { SEARCH, follow, locate, searchField } from "./dom.ts";
import { begin, pick, settled, type Call } from "./evidence.ts";
import { replies } from "./store.ts";

export const people: Record<string, Command<any>> = {
  followProfile: ({ document }: CommandContext, args: Call & { handle: string; id: string }) => {
    const button = follow(document, args.handle, args.id);
    if (!button || args.target !== `follow ${args.id}`) throw new Error("No matching profile");
    const { question, proof } = change("follow", true);
    let spent = false;
    return {
      steps: [{ op: "click", target: locate(button) }],
      guard: (element: Element | null) => {
        if (spent || element !== button || follow(document, args.handle, args.id) !== button) return false;
        spent = true;
        begin({ ...pick(args), question, names: variables => String(variables.target_user_id) === args.id, proof: proof(args.id) });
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
    return { steps: [{ op: "fill", target: { css: SEARCH }, value: args.query }], guard: searchField(document, /^\/explore\/search\/?$/), until: () => replies(list) > 0, deadlineMs: 10_000 };
  },
};
