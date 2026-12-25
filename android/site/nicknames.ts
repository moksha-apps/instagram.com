import type { Command, CommandContext, Step } from "@moksha/page";
import { details, detailsBack, here, open, owns, SOON } from "./chat.ts";
import { chatOf } from "./direct.ts";
import { kept } from "./dom.ts";
import { already, begin, mark, pick, settled, type Call } from "./evidence.ts";
import { viewer } from "./identity.ts";
import { knows } from "./store.ts";
import { list } from "./values.ts";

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
  return [...details(doc), { op: "click", target: { css: '[role="button"]', text: "Nicknames", exact: true, nth: 0 }, ...SOON }];
}

/** The person that a row of the window, or anything in it, stands for. */
const whose = (element: Element | null) => kept(element, props => props.userRef?.id);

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

  /** No [text] takes the name away. */
  setNickname: ({ document }: CommandContext, args: Named & { id: string; handle: string; text: string }) => {
    const found = open(document, args.chat);
    const steps: Step[] = [...way(document), { op: "click", target: { css: `${WINDOW} [role="button"] span`, text: args.handle, exact: true, nth: 0 }, ...SOON },
      { op: "fill", target: { css: FIELD }, value: args.text, ...SOON },
      { op: "click", target: { css: `${WINDOW} [role="button"] [role="button"]:has(svg[aria-label="Save"])`, nth: 0 }, ...SOON }];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        // One person's nickname can be the handle of another, so the words on a row do not say whose it is.
        if (completed >= steps.length - 3 && whose(element) !== args.id) return false;
        if (completed < steps.length - 1) return true;
        const field = document.querySelector<HTMLInputElement>(FIELD);
        if (!owns(document, args.chat) || field?.value !== args.text || whose(field) !== args.id) return false;
        begin({ ...pick(args), question: /EditNickname\w*Mutation$/, names: ({ metadata, data }) => chatOf(metadata?.ig_thread_igid) === found && data?.user_igid === args.id && (data.nickname ?? "") === args.text,
          proof: ({ data }) => {
            const names = data?.xig_direct_change_nickname_with_validated_nickname?.nicknames;
            return Array.isArray(names) && (list(names).find(one => one.igid === args.id)?.nickname ?? "") === args.text;
          } });
        return true;
      },
      until: after(document, () => settled(args.submissionId)),
      deadlineMs: 16_000,
    };
  },

  /** Who else may change what the reader is called here. */
  setNicknameEditors: ({ document }: CommandContext, args: Named & { who: typeof WHO[number] }) => {
    const found = open(document, args.chat);
    const me = (viewer(document) || null)?.id;
    const steps: Step[] = [...way(document), word("Change who can edit your nickname"), { op: "click", target: { css: `${WINDOW} input[type="radio"]`, nth: WHO.indexOf(args.who) }, force: true, ...SOON }];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        if (completed < steps.length - 1) return true;
        const choice = element as HTMLInputElement | null;
        if (!owns(document, args.chat) || choice?.value !== args.who || choice.checked) return false;
        begin({ ...pick(args), question: /NicknameSettings\w*Mutation$/, names: ({ metadata, data }) => chatOf(metadata?.ig_thread_igid) === found && data?.nickname_setting === args.who,
          proof: ({ data }) => list(data?.xig_direct_change_nickname_settings_with_validated_setting?.nicknames_setting).some(one => one.user_igid === me && one.nickname_setting === args.who) });
        return true;
      },
      until: after(document, () => settled(args.submissionId)),
      deadlineMs: 16_000,
    };
  },
};
