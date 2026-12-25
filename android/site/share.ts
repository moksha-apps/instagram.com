import type { Command, CommandContext } from "@moksha/page";
import { control, locate } from "./dom.ts";
import { begin, made, mark, pick, settled, type Call } from "./evidence.ts";
import { person } from "./media.ts";
import { accept, info, isListed, replies, type Row } from "./store.ts";
import { id, list, text, type Json } from "./values.ts";

const SHEET = '[role="dialog"][aria-label="Share"]';
// A story has a sheet of its own. It shows whom one chose as a button before the search field, and always has the message field.
const FIND = `${SHEET} input:is([placeholder="Search"],[name="queryBox"])`;
const WORDS = `${SHEET} input[placeholder^="Write a message"]`;
const OPTION = `${SHEET} [role="option"]`;
const TICK = `${SHEET} svg[aria-label="Checkmark filled icon"],${SHEET} div:has(~ [name="queryBox"]) [role="button"]`;
const CLOSE = `${SHEET} [role="button"]:is([aria-label="Close"],:has(svg[aria-label="Close"]))`;

const sheet = (doc: Document) => doc.querySelector(SHEET);
const ticks = (doc: Document) => doc.querySelectorAll(TICK).length;
/** The row of someone, told by the username under the name. A name above a username can be somebody else's username. */
function option(doc: Document, handle: string): Element | undefined {
  const found = [...doc.querySelectorAll(OPTION)].filter(row => {
    const words = [...row.querySelectorAll("span")].filter(part => !part.childElementCount).map(part => part.textContent?.trim()).filter(Boolean);
    return words.lastIndexOf(handle) > 0 || words.length === 1 && words[0] === handle;
  });
  return found.length === 1 ? found[0] : undefined;
}

/** The post, or the slide of a story, the open sheet belongs to. */
let opened = "";

const rows = (users: Json[]): Row[] => users.flatMap(user => {
  const who = user.is_meta_ai_bot === true ? null : person(user);
  return who ? [{ key: String(who.id), kind: "person", data: { ...who, fbid: id(user.interop_messaging_user_fbid) } }] : [];
});

/** The people Instagram offers first, and those it finds for some words. */
export const shareAnswers = {
  get_paginated_share_sheet_ranked_items: (value: Json) => accept("recipients", { rows: rows(list(value.ranked_items)), append: false, more: false }),
  xfb_combinedIGSearchQuery: (value: Json, asked: { variables: Json }) =>
    accept(`recipients:${text(asked.variables.search_text, 100)}`, { rows: rows(list(value.search_messenger_contact_v2)), append: false, more: false }),
};

export const share: Record<string, Command<any>> = {
  /** Opens Instagram's share sheet over the page, with nobody chosen. One left over from before is closed first. */
  openShare: ({ document }: CommandContext, args: Call & { code: string }) => {
    const there = sheet(document);
    const ready = () => !!document.querySelector(FIND) && replies("recipients") > 0;
    const until = () => ready() && (mark(args), true);
    // The host confirms only what did something, so a sheet that is ready gets a press in its search.
    if (there && opened === args.code && !ticks(document) && ready()) return { steps: [{ op: "click", target: { css: FIND } }], until, deadlineMs: 5_000 };
    const found = control(document, args.code, "share");
    if (!found) throw new Error("What is shared is not on the page");
    const press = { op: "click" as const, target: locate(found.element) };
    opened = args.code;
    return {
      steps: there ? [{ op: "click", target: { css: CLOSE } }, { op: "wait", for: { target: { css: SHEET }, state: "detached" }, timeoutMs: 3_000 }, press] : [press],
      guard: (element: Element) => !!sheet(document) || control(document, args.code, "share")?.element === element,
      until,
      deadlineMs: 12_000,
    };
  },

  /** Lists the people found for some words. With [handle], it waits for that person's own row. */
  findShare: (_: CommandContext, args: Call & { query: string; handle?: string }) => {
    let since = 0;
    return {
      steps: [{ op: "fill", target: { css: FIND }, value: args.query }],
      until: (doc: Document) => {
        if (!replies(`recipients:${args.query}`) || args.handle && !option(doc, args.handle)) return false;
        // The rows change a moment after the answer.
        since ||= Date.now();
        return Date.now() - since > 400 && (mark(args), true);
      },
      deadlineMs: 10_000,
    };
  },

  closeShare: ({ document }: CommandContext, args: Call) => {
    if (!sheet(document)) return { satisfied: true };
    return { steps: [{ op: "click", target: { css: CLOSE } }], until: (doc: Document) => !sheet(doc) && (mark(args), true), deadlineMs: 5_000 };
  },

  /** Sends what the open sheet belongs to to one person, whose row is listed there now, with a few words when given. */
  share: ({ document }: CommandContext, args: Call & { ask: string; id: string; fbid: string; handle: string; code: string; text: string }) => {
    // The rows on the page are those found for the handle, and that answer has to give it to this person.
    const theirs = () => isListed(`recipients:${args.handle}`, args.handle, args.id) ? option(document, args.handle) : undefined;
    const row = theirs();
    if (!row || opened !== args.code || ticks(document)) throw new Error("The person is not in the share sheet");
    const words = args.text.trim();
    // The words go as a message of their own, after the post or the story.
    const told: { post?: boolean; words?: boolean } = {};
    let answer: keyof typeof told = "post";
    // Choosing someone swaps the rows for faces, and only then draws the tick and the message field.
    const chosen = 2;
    const last = words ? 3 : 2;
    return {
      steps: [
        { op: "click", target: locate(row) },
        { op: "wait", for: { target: { css: TICK }, state: "attached" }, timeoutMs: 4_000 },
        ...(words ? [{ op: "fill" as const, target: { css: WORDS }, value: words }] : []),
        { op: "click", target: { css: `${SHEET} [role="button"]`, text: "Send", exact: true } },
      ],
      guard: (element: Element | null, completed: number) => {
        if (completed === 0) return !!element && theirs() === element;
        if (completed < chosen) return true;
        if (ticks(document) !== 1) return false;
        if (completed < last) return true;
        if (words && document.querySelector<HTMLInputElement>(WORDS)?.value !== words) return false;
        begin({
          ...pick(args), question: /^IGDirect(\w*Share|TextSend)Mutation$/,
          names: (variables, response) => {
            answer = /TextSendMutation/.test(response.requestBody ?? "") ? "words" : "post";
            const sent = JSON.stringify(variables);
            return sent.includes(args.id) || !!args.fbid && sent.includes(args.fbid);
          },
          proof: made(/share|text_send/, value => !!value?.message_id),
          // One of the two may be refused while the other arrives, and only the one that failed may be sent again.
          part: accepted => {
            told[answer] = accepted;
            info("shared", { ask: args.ask, ...told, at: Date.now() });
            return told.post === undefined || words && told.words === undefined ? undefined : told.post && told.words !== false;
          },
        });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },
};
