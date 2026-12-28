import type { Command, CommandContext } from "@moksha/page";
import { begin, mark, pick, settled, unclear, type Call } from "./evidence.ts";
import { info } from "./store.ts";
import { id, type Json } from "./values.ts";

/** A story is made on the phone's own page, the only place Instagram offers one. */
const FIELD = 'input[type="file"][accept*="avif"]';

const STORY = '[role="button"]:has(svg[aria-label="Story"])';

/** Instagram draws the chosen photo itself, so pictures are let through until this is called with false or the page is loaded anew. */
export let pictures = (_on = true) => {};
export const whenComposing = (letThrough: (on?: boolean) => void) => { pictures = letThrough; };

type StoryShare = Call & { ai: boolean; ask: string; owner: string };

function published(reply: Json, owner: string): boolean {
  const status = reply.payload?.statusCode;
  if (status != null && Number(status) !== 200) return false;
  const media = reply.media ?? reply.payload?.media;
  const author = media?.user?.pk ?? media?.user?.id ?? media?.user_id;
  if (author != null && id(author) !== owner) return false;
  if (media?.id == null) return !!id(media?.pk);
  const [key, suffix, extra] = String(media.id).split("_");
  return !!id(key) && extra === undefined && (suffix === undefined || suffix === owner);
}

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

  storyShare: ({ document }: CommandContext, args: StoryShare) => ({
    steps: [
      ...(args.ai ? [{ op: "click" as const, target: { css: 'button, [role="button"]', text: "Add AI label", exact: true }, timeoutMs: 8_000 }] : []),
      { op: "click" as const, target: { css: 'button, [role="button"]', text: "Add to your story", exact: true }, timeoutMs: 8_000 },
    ],
    guard: (element: Element | null) => {
      if (!args.ask || !id(args.owner) || args.target !== "story " + args.owner) return false;
      if (!/^\/create\/story(?:\/|$)/.test(document.location.pathname)) return false;
      const label = element?.textContent?.trim();
      if (label === "Add to your story") {
        // A click only starts the upload. Ignore older responses, processing
        // acknowledgements and answers that do not identify published media.
        const started = Date.now();
        let upload: string | undefined;
        begin({
          ...pick(args), question: /\/(?:rupload_igphoto|configure_to_story)(?:[/?]|$)/,
          names: (_, response, reply) => {
            if (response.method !== "POST" || response.sentAt === undefined || response.sentAt < started) return false;
            const path = new URL(response.url, document.location.origin).pathname;
            // Instagram first takes the file, then publishes that upload.
            // An older post can still be processing on the same account.
            if (path.startsWith("/rupload_igphoto/")) {
              const photo = id(reply?.upload_id);
              if (response.status === 200 && reply?.status !== "fail" && photo) {
                upload = upload === undefined || upload === photo ? photo : "";
              }
              return false;
            }
            if (!upload || !/^\/api\/v1\/(?:web\/)?(?:create|media)\/configure_to_story\/?$/.test(path)) return false;
            const requested = new URLSearchParams(response.requestBody).getAll("upload_id");
            const ids = [...requested, reply?.upload_id, reply?.payload?.upload_id].filter(value => value != null);
            if (!ids.length || ids.some(value => id(value) !== upload)) return false;
            const status = Number(reply?.payload?.statusCode ?? response.status);
            return (response.status === 200 || response.status >= 400) &&
              (status === 200 || status >= 400 && status < 500 && !unclear(status));
          },
          proof: reply => published(reply, args.owner),
          part: ok => { info("story sent", { ask: args.ask, ok }); return ok; },
        });
        return true;
      }
      return args.ai && label === "Add AI label";
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  }),
};
