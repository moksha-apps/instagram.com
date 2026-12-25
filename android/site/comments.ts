import type { Command, CommandContext } from "@moksha/page";
import { holder, locate } from "./dom.ts";
import { begin, mark, pick, settled, type Call } from "./evidence.ts";
import { knows, replies } from "./store.ts";
import type { Json } from "./values.ts";

/** A comment shows its number only once somebody liked it. Its writer, its second and its words tell it apart before that. */
interface Named { id: string; handle: string; at: number; text: string }

const ROW = '[data-polaris-long-press="true"]';
const BUTTON = '[role="button"],button';

const plain = (value: string) => value.replace(/\s+/g, "");
/** Whether these are the words of the comment itself, and not of its buttons or its writer. Long comments are cut short on the page. */
function holds(row: Element, text: string): boolean {
  const wanted = plain(text);
  if (!wanted) return false;
  return [...row.querySelectorAll("span,div,h1,h2,h3")].some(part => {
    // The writer and the words share one button of their own. Reply and Like are buttons without a link.
    if (part.closest("a,time") || part.querySelector("time") || !part.closest(BUTTON)?.querySelector("a")) return false;
    const shown = plain(part.textContent ?? "");
    return shown === wanted || wanted.length > 60 && shown.startsWith(wanted.slice(0, 60));
  });
}

/**
 * The one row of this comment, by its number, or else by its writer, its second and its words together. Null as well when
 * more than one could be it, so that nothing is done to another. A comment without words, such as a GIF, needs its number.
 */
function row(doc: Document, { id, handle, at, text }: Named): Element | null {
  const found = [...doc.querySelectorAll(ROW)].filter(element => {
    const written = Date.parse(element.querySelector("time")?.getAttribute("datetime") ?? "") / 1000;
    const links = [...element.querySelectorAll("a")].map(link => link.pathname);
    // The writer comes first. A later link may be somebody the comment only mentions.
    if (Math.floor(written) !== at || links.find(path => /^\/[\w.]+\/$/.test(path)) !== `/${handle}/`) return false;
    const number = links.map(path => /\/c\/(\d+)\//.exec(path)?.[1]).find(Boolean);
    return number ? number === id : holds(element, text);
  });
  return found.length === 1 ? found[0]! : null;
}

const said = (element: Element) => element.textContent?.trim() ?? "";
const words = (root: ParentNode, text: string) => [...root.querySelectorAll(BUTTON)].find(element => said(element) === text) ?? null;

function heart(doc: Document, named: Named): { element: Element; on: boolean } | null {
  const holder = row(doc, named);
  const drawing = holder?.querySelector('svg[aria-label="Like"],svg[aria-label="Unlike"]');
  const element = drawing?.closest(BUTTON);
  return element && element !== holder ? { element, on: drawing!.getAttribute("aria-label") === "Unlike" } : null;
}

/** The button under a comment that opens its replies, or more of them. */
function opener(doc: Document, named: Named): Element | null {
  let at: Element | null = row(doc, named);
  for (let up = 0; at && up < 3; up++, at = at.parentElement) {
    const next = at.nextElementSibling;
    const found = next && [...next.querySelectorAll(BUTTON), next].find(element => /^View .*repl/i.test(said(element)) && element.matches(BUTTON));
    if (found) return found;
  }
  return null;
}

/** The button that turns foreign words into the reader's language, and what it says once it has. */
const TRANSLATE = "See translation";
const ORIGINAL = "See original";

/** What holds the words to translate: one comment, or the caption's article. Comments never count as part of the caption. */
function foreign(doc: Document, code: string, comment?: Named): ((text: string) => HTMLElement | undefined) | null {
  const root = comment ? row(doc, comment) : holder(doc, code) ?? (doc.location.pathname.includes(`/${code}/comments/`) ? doc.body : null);
  return root && (text => [...root.querySelectorAll<HTMLElement>(BUTTON)].find(button => said(button) === text && (!!comment || !button.closest(ROW))));
}

const field = (doc: Document) => doc.querySelector<HTMLTextAreaElement>("form textarea");

/** Whether the comment box answers one comment, and whose. */
const answers = (doc: Document) => /Replying to ([\w.]+)/.exec(field(doc)?.closest("form")?.parentElement?.innerText ?? "")?.[1] ?? "";

/**
 * Whether these are the words, the post and the comment that were asked for.
 *
 * Instagram sends the number of an answered comment as a JavaScript number, which rounds its last digits. When rounding
 * changes it, Instagram does not find that comment and keeps the reply as an ordinary comment.
 */
function written(variables: Json, { text, post, to }: { text: string; post: string; to?: Named & { thread: string } }): boolean {
  const sent = JSON.stringify(variables);
  return sent.includes(JSON.stringify(text.trim()).slice(1, -1)) && sent.includes(post) && (!to || [to.id, to.thread].some(id => sent.includes(id) || sent.includes(String(Number(id)))));
}

export const comments: Record<string, Command<any>> = {
  /** Writes a comment. The words are read back from Instagram's own box just before Post is pressed. */
  addComment: ({ document }: CommandContext, args: Call & { text: string; post: string; to?: Named & { thread: string } }) => {
    const box = field(document);
    if (!box) throw new Error("The comment box is not on the page");
    const { to } = args;
    const answer = () => { const found = to && row(document, to); return found ? words(found, "Reply") : null; };
    const reply = answer();
    if (to && !reply) throw new Error("The comment is not on the page");
    if (!to && answers(document)) throw new Error("The comment box still answers someone");
    const first = reply ? [{ op: "click" as const, target: locate(reply) }] : [];
    return {
      steps: [...first, { op: "fill", target: { css: "form textarea" }, value: args.text }, { op: "click", target: { css: 'form [role="button"],form button', text: "Post", exact: true } }],
      guard: (element: Element | null, completed: number) => {
        if (completed < first.length) return !!element && answer() === element;
        if (completed < first.length + 1) return true;
        if (field(document)?.value !== args.text || answers(document) !== (to?.handle ?? "")) return false;
        begin({ ...pick(args), question: /PostCommentInput\w*Mutation$/, names: variables => written(variables, args), proof: reply => !!reply.data?.xig_comment_create?.comment?.pk });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  setCommentLiked: ({ document }: CommandContext, args: Call & Named & { on: boolean }) => {
    const found = heart(document, args);
    if (!found) throw new Error("The comment is not on the page");
    if (found.on === args.on) return { satisfied: true };
    return {
      steps: [{ op: "click", target: locate(found.element) }],
      guard: (element: Element | null) => {
        const now = heart(document, args);
        if (!element || now?.element !== element || now.on === args.on) return false;
        begin({ ...pick(args), question: args.on ? /CommentLikeMutation$/ : /CommentUnlikeMutation$/, names: variables => JSON.stringify(variables).includes(args.id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  /** Instagram offers Delete after a long press, only where the reader may use it. */
  deleteComment: ({ document }: CommandContext, args: Call & Named) => {
    const found = row(document, args);
    if (!found) throw new Error("The comment is not on the page");
    // A dialog that was open before belongs to something else.
    if (document.querySelector('[role="dialog"] button')) throw new Error("Another dialog is open");
    return {
      steps: [{ op: "longPress", target: locate(found), ms: 900 }, { op: "click", target: { css: '[role="dialog"] button', text: "Delete", exact: true } }],
      guard: (element: Element | null, completed: number) => {
        if (completed === 0) return element !== null && row(document, args) === element;
        begin({ ...pick(args), question: /DeleteCommentMutation$/, names: variables => JSON.stringify(variables).includes(args.id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  openReplies: ({ document }: CommandContext, args: Call & Named & { list: string }) => {
    const found = opener(document, args);
    if (!found) throw new Error("There are no more replies on the page");
    const before = replies(args.list);
    return { steps: [{ op: "click", target: locate(found) }], until: () => replies(args.list) > before, deadlineMs: 13_000 };
  },

  /**
   * Asks Instagram for its translation of a caption or a comment, which arrives as a record of its own. The page then
   * goes back to the words as they were written, since comments are told apart by them.
   */
  translate: ({ document }: CommandContext, args: Call & { id: string; code: string; comment?: Named }) => {
    const key = `translation:${args.id}`;
    if (knows(key)) { mark(args); return { satisfied: true }; }
    const find = foreign(document, args.code, args.comment);
    const found = find?.(TRANSLATE);
    if (!find || !found) throw new Error("There is nothing to translate on the page");
    let came = 0;
    return {
      steps: [{ op: "click", target: locate(found) }],
      guard: (element: Element | null) => element === found && said(found) === TRANSLATE,
      until: () => {
        if (!knows(key)) return false;
        came ||= Date.now();
        const back = find(ORIGINAL);
        // The answer is read a moment before the page draws it. An empty one may leave the button as it was.
        if (!back && Date.now() - came < 1_000) return false;
        back?.click();
        mark(args);
        return true;
      },
      deadlineMs: 13_000,
    };
  },
};
