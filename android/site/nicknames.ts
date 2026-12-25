import type { Command, CommandContext, Step } from "@moksha/page";
import { button, closeDetails, here, press, SOON } from "./chat.ts";
import { chatOf } from "./direct.ts";
import { begin, mark, pick, settled, type Call } from "./evidence.ts";
import { knows } from "./store.ts";

/* The names people have in one chat only. Instagram keeps them in a window over the chat's details. */

interface Named extends Call { chat: string }

const WINDOW = '[role="dialog"]';
const FIELD = `${WINDOW} input[name="nickname"]`;
/** The website's own order. */
const WHO = ["EVERYONE", "PEOPLE_YOU_FOLLOW", "ONLY_YOU"] as const;
const word = (text: string): Step => ({ op: "click", target: { css: `${WINDOW} [role="button"]`, text, exact: true, nth: 0 }, ...SOON });

/** The way to the window from wherever an earlier action left the page. */
function way(doc: Document): Step[] {
  if (doc.querySelector(WINDOW)) leave(doc);
  const open = doc.querySelector('[role="switch"]');
  const info = button(doc, "Conversation information");
  if (!open && !info) throw new Error("The chat has no details on the page");
  return [...(open ? [] : [press(info!)]), { op: "click", target: { css: '[role="button"]', text: "Nicknames", exact: true, nth: 0 }, ...SOON }];
}

/** Closes the window and then the details below it. True once both are gone. */
function leave(doc: Document): boolean {
  if (doc.querySelector(WINDOW)) {
    (doc.activeElement ?? doc.body).dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", code: "Escape", keyCode: 27, bubbles: true }));
    return false;
  }
  // A window that is still fading takes the press, so this can need another go.
  closeDetails(doc);
  return !doc.querySelector('[role="switch"]');
}

/** Holds once [done] does and the page is back at the chat. A window that stays open does not undo what was done. */
function after(doc: Document, done: () => boolean) {
  let since = 0;
  return () => {
    if (!since && !done()) return false;
    since ||= Date.now();
    return leave(doc) || Date.now() - since > 2_500;
  };
}

export const nicknames: Record<string, Command<any>> = {
  openNicknames: ({ document }: CommandContext, args: Named) => {
    const key = () => `nicknames:${here(document, args.chat).key}`;
    if (knows(key())) { mark(args); return { satisfied: true }; }
    const back = after(document, () => knows(key()) && !!document.querySelector(WINDOW));
    return { steps: way(document), until: () => { if (!back()) return false; mark(args); return true; }, deadlineMs: 14_000 };
  },

  /** No [text] takes the name away. */
  setNickname: ({ document }: CommandContext, args: Named & { id: string; handle: string; text: string }) => {
    const found = here(document, args.chat);
    const steps: Step[] = [...way(document), { op: "click", target: { css: `${WINDOW} [role="button"] span`, text: args.handle, exact: true, nth: 0 }, ...SOON },
      { op: "fill", target: { css: FIELD }, value: args.text, ...SOON },
      { op: "click", target: { css: `${WINDOW} [role="button"] [role="button"]:has(svg[aria-label="Save"])`, nth: 0 }, ...SOON }];
    return {
      steps,
      guard: (_: Element | null, completed: number) => {
        if (completed < steps.length - 1) return true;
        if (document.querySelector<HTMLInputElement>(FIELD)?.value !== args.text) return false;
        begin({ ...pick(args), question: /EditNickname\w*Mutation$/, names: ({ metadata, data }) => chatOf(metadata?.ig_thread_igid) === found && data?.user_igid === args.id && (data.nickname ?? "") === args.text });
        return true;
      },
      until: after(document, () => settled(args.submissionId)),
      deadlineMs: 16_000,
    };
  },

  /** Who else may change what the reader is called here. */
  setNicknameEditors: ({ document }: CommandContext, args: Named & { who: typeof WHO[number] }) => {
    const found = here(document, args.chat);
    const steps: Step[] = [...way(document), word("Change who can edit your nickname"), { op: "click", target: { css: `${WINDOW} input[type="radio"]`, nth: WHO.indexOf(args.who) }, force: true, ...SOON }];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        if (completed < steps.length - 1) return true;
        const choice = element as HTMLInputElement | null;
        if (choice?.value !== args.who || choice.checked) return false;
        begin({ ...pick(args), question: /NicknameSettings\w*Mutation$/, names: ({ metadata, data }) => chatOf(metadata?.ig_thread_igid) === found && data?.nickname_setting === args.who });
        return true;
      },
      until: after(document, () => settled(args.submissionId)),
      deadlineMs: 16_000,
    };
  },
};
