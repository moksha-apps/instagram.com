import type { Command, CommandContext } from "@moksha/page";
import { locate } from "./dom.ts";
import { begin, pick, settled, type Call } from "./evidence.ts";
import { replies } from "./store.ts";

/** A comment has no address of its own on the page. Its writer and its second tell it apart. */
interface Named { handle: string; at: number }

const ROW = '[data-polaris-long-press="true"]';
const BUTTON = '[role="button"],button';

function row(doc: Document, { handle, at }: Named): Element | null {
  for (const element of doc.querySelectorAll(ROW)) {
    const written = Date.parse(element.querySelector("time")?.getAttribute("datetime") ?? "") / 1000;
    if (Math.floor(written) === at && [...element.querySelectorAll("a")].some(link => link.pathname === `/${handle}/`)) return element;
  }
  return null;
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

export const comments: Record<string, Command<any>> = {
  /** Writes a comment. The words are read back from Instagram's own box just before Post is pressed. */
  addComment: ({ document }: CommandContext, args: Call & { text: string; to?: Named }) => {
    const box = field(document);
    if (!box) throw new Error("The comment box is not on the page");
    const { to } = args;
    const reply = to && words(row(document, to) ?? document.createElement("p"), "Reply");
    if (to && !reply) throw new Error("The comment is not on the page");
    if (!to && answers(document)) throw new Error("The comment box still answers someone");
    const first = reply ? [{ op: "click" as const, target: locate(document, reply) }] : [];
    return {
      steps: [...first, { op: "fill", target: { css: "form textarea" }, value: args.text }, { op: "click", target: { css: 'form [role="button"],form button', text: "Post", exact: true } }],
      guard: (_: Element | null, completed: number) => {
        if (completed < first.length + 1) return true;
        if (field(document)?.value !== args.text || answers(document) !== (to?.handle ?? "")) return false;
        begin({ ...pick(args), question: /PostCommentInput\w*Mutation$/, names: variables => JSON.stringify(variables).includes(JSON.stringify(args.text.trim()).slice(1, -1)), proof: reply => !!reply.data?.xig_comment_create?.comment?.pk });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  setCommentLiked: ({ document }: CommandContext, args: Call & Named & { id: string; on: boolean }) => {
    const found = heart(document, args);
    if (!found) throw new Error("The comment is not on the page");
    if (found.on === args.on) return { satisfied: true };
    return {
      steps: [{ op: "click", target: locate(document, found.element) }],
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
  deleteComment: ({ document }: CommandContext, args: Call & Named & { id: string }) => {
    const found = row(document, args);
    if (!found) throw new Error("The comment is not on the page");
    return {
      steps: [{ op: "longPress", target: locate(document, found, ROW), ms: 900 }, { op: "click", target: { css: '[role="dialog"] button', text: "Delete", exact: true } }],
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
    return { steps: [{ op: "click", target: locate(document, found) }], until: () => replies(args.list) > before, deadlineMs: 13_000 };
  },
};
