import type { Command, CommandContext, Step } from "@moksha/page";
import { details, detailsBack, here, open, SOON } from "./chat.ts";
import { already, mark, type Call } from "./evidence.ts";
import { knows } from "./store.ts";

/* The names people have in one chat only. Instagram keeps them in a window over the chat's details. The applet only reads them. */

interface Named extends Call { chat: string }

const WINDOW = '[role="dialog"]';

/** The way to the window from wherever an earlier action left the page. */
function way(doc: Document): Step[] {
  if (doc.querySelector(WINDOW)) leave(doc);
  return [...details(doc), { op: "click", target: { css: '[role="button"]', text: "Nicknames", exact: true, strict: true }, ...SOON }];
}

/** Closes the window and then the details below it. True once both are gone. */
function leave(doc: Document): boolean {
  if (doc.querySelector(WINDOW)) {
    (doc.activeElement ?? doc.body).dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", code: "Escape", keyCode: 27, bubbles: true }));
    return false;
  }
  // A window that is still fading takes the press, so this can need another go.
  detailsBack(doc)?.click();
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
    if (knows(key())) return already(args);
    open(document, args.chat);
    const back = after(document, () => knows(key()) && !!document.querySelector(WINDOW));
    return { steps: way(document), until: () => { if (!back()) return false; mark(args); return true; }, deadlineMs: 14_000 };
  },
};
