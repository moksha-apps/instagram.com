import type { Command, CommandContext } from "@moksha/page";
import { mark, settled, type Call } from "./evidence.ts";

/** A story is made on the phone's own page, the only place Instagram offers one. */
const FIELD = 'input[type="file"][accept*="avif"]';

const STORY = '[role="button"]:has(svg[aria-label="Story"])';

/** Instagram draws the chosen photo itself, so pictures are let through until this is called with false or the page is loaded anew. */
export let pictures = (_on = true) => {};
export const whenComposing = (letThrough: (on?: boolean) => void) => { pictures = letThrough; };

export const compose: Record<string, Command<any>> = {
  /** Ends at another address, which ends the command too. The applet then looks where the page is. */
  storyAttach: ({ document }: CommandContext, args: Call & { files: string[] }) => {
    pictures();
    return {
      steps: [
        // A second press would close the choice again.
        ...(document.querySelector(STORY) ? [] : [{ op: "click" as const, target: { css: 'a:has(svg[aria-label="Create"])' }, timeoutMs: 8_000 }]),
        { op: "click", target: { css: STORY }, timeoutMs: 6_000 },
        { op: "attachFiles", target: { css: FIELD }, files: args.files, timeoutMs: 2_000 },
      ],
      until: () => { if (!document.location.pathname.startsWith("/create/story")) return false; mark(args); return settled(args.submissionId); },
      deadlineMs: 14_000,
    };
  },

  storyShare: (_: CommandContext, args: Call & { ai: boolean }) => ({
    steps: [
      ...(args.ai ? [{ op: "click" as const, target: { css: 'button, [role="button"]', text: "Add AI label", exact: true }, timeoutMs: 8_000 }] : []),
      { op: "click" as const, target: { css: 'button, [role="button"]', text: "Add to your story", exact: true }, timeoutMs: 8_000 },
    ],
    guard: (element: Element | null) => { if (element?.textContent?.includes("Add to your story")) mark(args); return true; },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  }),
};
