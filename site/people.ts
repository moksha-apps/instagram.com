import { dialogAction, type Command, type CommandContext } from "@moksha/page";
import { change } from "./changes.ts";
import { SEARCH, follow, locate, searchField } from "./dom.ts";
import { begin, pick, settled, type Call } from "./evidence.ts";
import { replies } from "./store.ts";

export const people: Record<string, Command<any>> = {
  followProfile: ({ document }: CommandContext, args: Call & { handle: string; id: string; on: boolean }) => {
    const button = follow(document, args.handle, args.id, args.on);
    if (!button || args.target !== `follow ${args.id}`) throw new Error("No matching profile");
    const { question, proof } = change("follow", args.on);
    const confirm = args.on ? null : dialogAction(document, "Unfollow", dialog =>
      document.location.pathname.toLowerCase() === `/${args.handle.toLowerCase()}/` &&
      [...dialog.querySelectorAll("a,h1,h2,h3,span")].some(node =>
        node.textContent?.trim().replace(/^@/, "").toLowerCase() === args.handle.toLowerCase()));
    const opener = { op: "click" as const, target: locate(button) };
    let spent = false;
    return {
      steps: confirm ? [opener, confirm.step] : [opener],
      guard: (element: Element | null, completed: number) => {
        if (spent || follow(document, args.handle, args.id, args.on) !== button) return false;
        if (!completed && element !== button) return false;
        if (confirm && !completed) return true;
        if (confirm && !confirm.accepts(element)) return false;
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
