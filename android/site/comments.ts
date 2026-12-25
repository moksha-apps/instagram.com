import type { Command, CommandContext } from "@moksha/page";
import { locate } from "./dom.ts";
import { begin, pick, settled, type Call } from "./evidence.ts";
import { replies } from "./store.ts";
import type { Json } from "./values.ts";

/** A comment shows its number only once somebody liked it. Its writer, its second and its words tell it apart before that. */
interface Named { id: string; handle: string; at: number; text: string }

const ROW = '[data-polaris-long-press="true"]';
const BUTTON = '[role="button"],button';

const plain = (value: string) => value.replace(/\s+/g, "");
/** Long comments are cut short on the page. */
const holds = (element: Element, text: string) => plain(element.textContent ?? "").includes(plain(text).slice(0, 40));

/** The one row of this comment. Null as well when more than one could be it, so that nothing is done to another. */
function row(doc: Document, { id, handle, at, text }: Named): Element | null {
  let found = [...doc.querySelectorAll(ROW)].filter(element => {
    const written = Date.parse(element.querySelector("time")?.getAttribute("datetime") ?? "") / 1000;
    const links = [...element.querySelectorAll("a")].map(link => link.pathname);
    // The writer comes first. A later link may be somebody the comment only mentions.
    if (Math.floor(written) !== at || links.find(path => /^\/[\w.]+\/$/.test(path)) !== `/${handle}/`) return false;
    const number = links.map(path => /\/c\/(\d+)\//.exec(path)?.[1]).find(Boolean);
    return !number || number === id;
  });
  if (found.length > 1) found = found.filter(element => holds(element, text));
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
    const reply = to && words(row(document, to) ?? document.createElement("p"), "Reply");
    if (to && !reply) throw new Error("The comment is not on the page");
    if (!to && answers(document)) throw new Error("The comment box still answers someone");
    const first = reply ? [{ op: "click" as const, target: locate(reply) }] : [];
    return {
      steps: [...first, { op: "fill", target: { css: "form textarea" }, value: args.text }, { op: "click", target: { css: 'form [role="button"],form button', text: "Post", exact: true } }],
      guard: (_: Element | null, completed: number) => {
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
    const mine = () => { const found = row(document, args); return found && holds(found, args.text) ? found : null; };
    const found = mine();
    if (!found) throw new Error("The comment is not on the page");
    return {
      steps: [{ op: "longPress", target: locate(found), ms: 900 }, { op: "click", target: { css: '[role="dialog"] button', text: "Delete", exact: true } }],
      guard: (element: Element | null, completed: number) => {
        if (completed === 0) return element !== null && mine() === element;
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
};
