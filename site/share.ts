import type { Command } from "@moksha/page";
import { bookmark, locate, mentions, sole } from "./dom.ts";
import { begin, made, pick, settled, type Call } from "./evidence.ts";

// Match the account number too. A username from an older inbox can
// belong to a different person when the share dialog searches for it.
let lookup: { handle: string; person: string; matched: boolean } | undefined;
export function shareResults(query: string, people: { id: string; handle: string }[]) {
  if (!lookup || query !== lookup.handle) return;
  const rows = people.filter(who => who.handle === query);
  lookup.matched = rows.length === 1 && rows[0]?.id === lookup.person;
}

const SHEET = '[role="dialog"][aria-label="Share"]';
const SEARCH = SHEET + ' input[placeholder="Search"]';
const MESSAGE = SHEET + ' input[placeholder^="Write a message"]';
const TICK = 'svg[aria-label="Checkmark filled icon"]';

interface Share extends Call { code: string; media: string; handle: string; person: string; text: string }

/** One selected recipient, one post, one Send. Never match a display name
 * in place of the username on the second line of a search result. */
export const share: Command<Share> = ({ document: doc }, args) => {
  const { code, handle, person, media, text } = args;
  const article = () => bookmark(doc, code)?.element.closest("article");
  const post = article();
  const toolbar = bookmark(doc, code)?.element.closest("section");
  const opener = toolbar && sole(toolbar.querySelectorAll('svg[aria-label="Share"]'))?.closest('button,[role="button"]');
  const sheet = () => sole(doc.querySelectorAll(SHEET));
  if (!post || !opener || doc.querySelector(SHEET) || args.target !== `share ${code} ${person}` ||
      !/^[\w.]{1,30}$/.test(handle) || !/^\d+$/.test(person) || !/^\d+$/.test(media))
    throw new Error("No matching post to share");
  const input = (css: string) => sole(doc.querySelectorAll<HTMLInputElement>(css));
  const search = { css: SEARCH, strict: true };
  const wanted = { handle, person, matched: false };
  let dialog: Element | undefined;
  let selected = "";
  let sent = false;
  const confirmed: { post?: boolean; text?: boolean } = {};
  let part: keyof typeof confirmed = "post";
  return {
    steps: [
      { op: "click", target: locate(opener) },
      { op: "click", target: search, timeoutMs: 4000 },
      { op: "fill", target: search, value: handle },
      { op: "click", target: { css: SHEET + ' [role="option"] span:not(:has(*))', text: handle, exact: true, strict: true }, timeoutMs: 5000 },
      ...(text ? [{ op: "fill" as const, target: { css: MESSAGE, strict: true }, value: text, timeoutMs: 3000 }] : []),
      { op: "click", target: { css: SHEET + ' [role="button"]', text: "Send", exact: true, strict: true }, timeoutMs: 3000 },
    ],
    guard: (el: Element | null, done: number) => {
      if (sent || !el || article() !== post) return false;
      if (!done) return el === opener && !sheet() && post.contains(el);
      const current = sheet();
      if (!current || !current.contains(el) || current.closest('[aria-hidden="true"]')) return false;
      if (done === 1) { dialog = current; lookup = wanted; }
      if (dialog !== current) return false;
      const ticks = current.querySelectorAll(TICK);
      if (done <= 2) return !ticks.length && el === input(SEARCH) && !input(SEARCH)?.value;
      if (!wanted.matched || lookup !== wanted) return false;
      if (done === 3) {
        const rows = [...current.querySelectorAll<HTMLElement>('[role="option"]')];
        const matches = rows.filter(row => row.innerText.split("\n")[1]?.trim() === handle);
        const row = matches[0];
        if (ticks.length || !row || matches.length !== 1 || !row.contains(el) || row.getAttribute("aria-selected") !== "false" ||
            input(SEARCH)?.value !== handle || rows.some(r => r.getAttribute("aria-selected") === "true")) return false;
        selected = row.innerText.split("\n")[0]!.trim();
        return !!selected;
      }
      const chosen = ticks[0]?.closest<HTMLElement>('[role="button"]');
      if (ticks.length !== 1 || !selected || chosen?.innerText.trim() !== selected) return false;
      const message = input(MESSAGE);
      if (!message) return false;
      if (text && done === 4) return el === message && !message.value;
      if (el.textContent?.trim() !== "Send" || message.value !== text) return false;
      sent = true;
      lookup = undefined;
      begin({ ...pick(args), question: /^IGDirect(\w*Share|TextSend)Mutation$/,
        names: v => {
          part = v.text?.sensitive_string_value === text && text ? "text" : "post";
          return mentions(v, person) && (part === "text" || mentions(v, media));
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
