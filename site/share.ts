import type { Command } from "@moksha/page";
import { bookmark, keptNumber, locate, mentions, sole } from "./dom.ts";
import { begin, made, mark, pick, settled, type Call } from "./evidence.ts";

// Match the account number too. A username from an older inbox can
// belong to a different person when the share dialog searches for it.
interface Choice {
  handle: string;
  person: string;
  post: Element;
  dialog: Element;
  matched: boolean;
  selected: string;
}
let lookup: Choice | undefined;
export function shareResults(query: string, people: { id: string; handle: string }[]) {
  if (!lookup || query !== lookup.handle) return;
  const person = lookup.person;
  const rows = people.filter(who => who.id === person || who.handle?.toLowerCase() === query.toLowerCase());
  lookup.matched = rows.length === 1 && rows[0]?.id === person && rows[0]?.handle === query;
}

const SHEET = '[role="dialog"][aria-label="Share"]';
const SEARCH = SHEET + ' input[placeholder="Search"]';
const MESSAGE = SHEET + ' input[placeholder^="Write a message"]';
const TICK = 'svg[aria-label="Checkmark filled icon"]';

interface Share extends Call { code: string; media: string; handle: string; person: string; text: string }

const sheet = (doc: Document) => sole(doc.querySelectorAll(SHEET));
const input = (doc: Document, css: string) => sole(doc.querySelectorAll<HTMLInputElement>(css));
const article = (doc: Document, code: string) => bookmark(doc, code)?.element.closest("article");

function current(doc: Document, args: Share, choice?: Choice): choice is Choice {
  return !!choice && lookup === choice && choice.person === args.person && choice.handle === args.handle &&
    choice.post === article(doc, args.code) && sheet(doc) === choice.dialog && !choice.dialog.closest('[aria-hidden="true"]');
}

/** A suggested person can appear before the search response verifies the ID.
 * Finish the search separately so selection waits for both sources. */
export const findShareRecipient: Command<Share> = ({ document: doc }, args) => {
  const { code, handle, person } = args;
  const post = article(doc, code);
  const toolbar = bookmark(doc, code)?.element.closest("section");
  const opener = toolbar && sole(toolbar.querySelectorAll('svg[aria-label="Share"]'))?.closest('button,[role="button"]');
  if (!post || !opener || doc.querySelector(SHEET) || args.target !== `find ${code} ${person}` ||
      !/^[\w.]{1,30}$/.test(handle) || !/^\d+$/.test(person)) throw new Error("No matching post to share");
  const search = { css: SEARCH, strict: true };
  let choice: Choice | undefined;
  return {
    steps: [
      { op: "click", target: locate(opener) },
      { op: "click", target: search, timeoutMs: 4000 },
      { op: "fill", target: search, value: handle },
    ],
    guard: (el: Element | null, done: number) => {
      if (!el || article(doc, code) !== post) return false;
      if (!done) return el === opener && !sheet(doc) && post.contains(el);
      const dialog = sheet(doc);
      const field = input(doc, SEARCH);
      if (!dialog || !dialog.contains(el) || dialog.querySelector(TICK) || el !== field || field.value) return false;
      if (done === 1) lookup = choice = { handle, person, post, dialog, matched: false, selected: "" };
      return current(doc, args, choice);
    },
    until: () => {
      if (!current(doc, args, choice) || !choice.matched || input(doc, SEARCH)?.value !== handle) return false;
      mark(args);
      return true;
    },
    deadlineMs: 10_000,
  };
};

function selected(doc: Document, args: Share, choice?: Choice): boolean {
  if (!current(doc, args, choice) || !choice.matched || !choice.selected) return false;
  const ticks = choice.dialog.querySelectorAll(TICK);
  const chip = ticks[0]?.closest<HTMLElement>('[role="button"]');
  return ticks.length === 1 && chip?.innerText.trim() === choice.selected && !!input(doc, MESSAGE);
}

/** Selecting a row does not submit the share. Bind the selected chip to this
 * exact dialog and person before giving the site any message text. */
export const selectShareRecipient: Command<Share> = ({ document: doc }, args) => {
  const choice = lookup;
  const { code, person, handle } = args;
  if (args.target !== `select ${code} ${person}` || !current(doc, args, choice) || !choice.matched)
    throw new Error("Recipient search changed");
  return {
    steps: [{ op: "click", target: { css: SHEET + ' [role="option"] span:not(:has(*))', text: handle, exact: true, strict: true }, timeoutMs: 5000 }],
    guard: (el: Element | null) => {
      if (!el || !current(doc, args, choice) || !choice.matched || choice.dialog.querySelector(TICK) ||
          input(doc, SEARCH)?.value !== handle) return false;
      const rows = [...choice.dialog.querySelectorAll<HTMLElement>('[role="option"]')];
      const row = sole(rows.filter(option => {
        const lines = option.innerText.trim().split("\n");
        return lines[1]?.trim() === handle || lines.length === 1 && lines[0] === handle &&
          keptNumber(option, /^\d+$/, 4) === person;
      }));
      if (!row?.contains(el) || row.getAttribute("aria-selected") !== "false" ||
          rows.some(r => r.getAttribute("aria-selected") === "true")) return false;
      choice.selected = row.innerText.trim().split("\n")[0]!.trim();
      return !!choice.selected;
    },
    until: () => {
      if (!selected(doc, args, choice)) return false;
      mark(args);
      return true;
    },
    deadlineMs: 8_000,
  };
};

export const share: Command<Share> = ({ document: doc }, args) => {
  const { code, person, media, text } = args;
  const choice = lookup;
  if (!choice || !selected(doc, args, choice) || args.target !== `share ${code} ${person}` || !/^\d+$/.test(media))
    throw new Error("No verified share recipient");
  let sent = false;
  const confirmed: { post?: boolean; text?: boolean } = {};
  let part: keyof typeof confirmed = "post";
  return {
    steps: [
      ...(text ? [{ op: "fill" as const, target: { css: MESSAGE, strict: true }, value: text, timeoutMs: 3000 }] : []),
      { op: "click", target: { css: SHEET + ' [role="button"]', text: "Send", exact: true, strict: true }, timeoutMs: 3000 },
    ],
    guard: (el: Element | null, done: number) => {
      if (sent || !el || !selected(doc, args, choice) || !choice.dialog.contains(el)) return false;
      const message = input(doc, MESSAGE);
      if (!message) return false;
      if (text && done === 0) return el === message && !message.value;
      if (el.textContent?.trim() !== "Send" || message.value !== text) return false;
      sent = true;
      lookup = undefined;
      begin({ ...pick(args), question: /^IGDirect(\w*Share|TextSend)Mutation$/,
        names: ({ text: note, ...destination }) => {
          part = note?.sensitive_string_value === text && text ? "text" : "post";
          return mentions(destination, person) && (part === "text" || mentions(destination, media));
        },
        proof: made(/share|text_send/, value => !!value?.message_id),
        part: accepted => {
          confirmed[part] = accepted;
          if (confirmed.post === undefined || text && confirmed.text === undefined) return undefined;
          // A split result needs inspection. Treating it as a failure
          // would invite sending the successful half a second time.
          if (text && confirmed.post !== confirmed.text) return undefined;
          return confirmed.post;
        },
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 16_000,
  };
};
