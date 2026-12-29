import type { Command, CommandContext, NetResponse } from "@moksha/page";
import { answersOnly, button, composer, EDITOR, isSend, open, owns, pressBeside, REMOVE, reset, rowButton, SEND, SOON, written } from "./chat.ts";
import { pictures } from "./compose.ts";
import { begin, mark, pick, settled, type Call } from "./evidence.ts";

const FILE = 'input[type="file"]';

let last = "";
/** When the file that waits now was handed over. */
let handed = 0;

/** Instagram names a file once it has all of it. The two layouts of the website upload to different addresses. */
export const UPLOADS = ["/ajax/mercury/upload.php", "rupload.instagram.com/messenger_"];
export function uploaded({ url, method, status, body, sentAt }: NetResponse): string {
  if (method !== "POST") return "";
  const { origin, pathname } = new URL(url, location.origin);
  if (!(origin === location.origin && pathname === UPLOADS[0]) &&
      !(origin === "https://rupload.instagram.com" && pathname.startsWith("/messenger_"))) return "";
  // A file of an earlier message may finish only now, and must not be taken for the one that waits.
  if (sentAt === undefined || sentAt < handed) return "";
  const media = status === 200 ? /"(?:media_id|fbid)"\s*:\s*"?(\d+)/.exec(body)?.[1] : null;
  if (media) last = media;
  return media ?? "";
}

const files: Record<"attach" | "send", Command<any>> = {
  /** Hands one file to the website, which starts to upload it at once. Nothing is sent by this. */
  attach: ({ document }: CommandContext, args: Call & { chat: string; files: string[]; reply?: string }) => {
    open(document, args.chat);
    if (!document.querySelector(FILE) || !composer(document)) throw new Error("Instagram takes no files here");
    pictures(true);
    last = "";
    handed = Date.now();
    const clear = written(document) ? [{ op: "press" as const, target: { css: EDITOR }, key: "a", modifiers: ["Control" as const], ...SOON }, { op: "press" as const, target: { css: EDITOR }, key: "Backspace", ...SOON }] : [];
    const before = [...reset(document), ...clear];
    return {
      steps: [...before, ...(args.reply ? [pressBeside(rowButton(document, args.reply, /^Reply to message/))] : []),
        { op: "attachFiles", target: { css: FILE }, files: args.files }],
      guard: (element: Element | null, completed: number) => {
        handed = Date.now();
        return owns(document, args.chat) && (!args.reply || completed !== before.length || answersOnly(document, args.reply, element));
      },
      until: () => {
        if (document.querySelectorAll(REMOVE).length !== 1) return false;
        mark(args);
        return true;
      },
      deadlineMs: 14_000,
    };
  },

  /** Sends the file that was handed over, and only that one. */
  send: ({ document }: CommandContext, args: Call & { chat: string; media: string; reply?: string }) => {
    open(document, args.chat);
    const ready = () => owns(document, args.chat) && document.querySelectorAll(REMOVE).length === 1 && last === args.media && !written(document) && !!button(document, "Cancel reply") === !!args.reply;
    if (!ready()) throw new Error("The file is no longer waiting on the page");
    return {
      steps: [SEND],
      guard: (element: Element | null) => {
        if (!isSend(element) || !ready()) return false;
        begin({ ...pick(args), question: /^IGDirectMediaSendMutation$/, names: variables => String(variables.attachment_fbid) === args.media,
          proof: reply => !!reply.data?.xig_direct_media_send_with_slide_messaging_response?.message_id });
        return true;
      },
      until: () => { const done = settled(args.submissionId); if (done) pictures(false); return done; },
      deadlineMs: 14_000,
    };
  },

};

/** On a phone the website takes photos only. Its desktop page takes everything. */
export const tray: Record<string, Command<any>> = {
  attachMedia: files.attach,
  sendMedia: files.send,
  deskFile: files.attach,
  deskFileSend: files.send,
};
