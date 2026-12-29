import type { Command, CommandContext } from "@moksha/page";
import { isDesk } from "./desk.ts";
import { commentHeart, commentRow, holder, locate, mentions, sole } from "./dom.ts";
import { begin, made, mark, pick, settled, typed, type Call } from "./evidence.ts";
import { comment as read } from "./replies.ts";
import { info, knows, replies } from "./store.ts";
import type { Json } from "./values.ts";

/**
 * A comment shows its number on a phone only once somebody liked it. Everything that changes Instagram needs that number,
 * from `commentRow`. Unfolding and translating only read, and may find a comment by its writer, its second and its words.
 */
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
    // Many words are cut after some letters, and a few lines after the first of them.
    const start = shown.replace(/(?:\.{3}|…)(?:more)?$/, "");
    return shown === wanted || start !== shown && start !== "" && wanted.startsWith(start);
  });
}

/** The row to read from: the one with this number, or the only one with this writer, second and words. Never one to change. */
function row(doc: Document, { id, handle, at, text }: Named): Element | null {
  const exact = commentRow(doc, id);
  if (exact || isDesk()) return exact;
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
const words = (root: ParentNode, text: string) => sole([...root.querySelectorAll(BUTTON)].filter(element => said(element) === text));

/** The button under a comment that opens its replies, or more of them. */
function opener(doc: Document, named: Named): Element | null {
  let at: Element | null = row(doc, named);
  for (let up = 0; at && up < 3; up++, at = at.parentElement) {
    const next = at.nextElementSibling;
    const found = next && sole([...next.querySelectorAll(BUTTON), next].filter(element => /^View .*repl/i.test(said(element)) && element.matches(BUTTON)));
    if (found) return found;
  }
  return null;
}

/** The button that turns foreign words into the reader's language, and what it says once it has. */
const TRANSLATE = "See translation";
const ORIGINAL = "See original";

/** What holds the words to translate: one comment, or the caption's article. Comments never count as part of the caption. */
function foreign(doc: Document, code: string, comment?: Named): ((text: string) => HTMLElement | null) | null {
  const root = comment ? row(doc, comment) : holder(doc, code) ?? (doc.location.pathname.includes(`/${code}/comments/`) ? doc.body : null);
  return root && (text => sole([...root.querySelectorAll<HTMLElement>(BUTTON)].filter(button => said(button) === text && (!!comment || !button.closest(ROW)))));
}

const field = (doc: Document) => sole(doc.querySelectorAll<HTMLTextAreaElement>("form textarea"));

/** Whether the comment box answers one comment, and whose. */
const answers = (doc: Document) => /Replying to ([\w.]+)/.exec(field(doc)?.closest("form")?.parentElement?.innerText ?? "")?.[1] ?? "";

/**
 * Whether Instagram was asked to add these words to this post, as an answer when one was meant. Its page sends the number of
 * the answered comment as a JavaScript number, which rounds its last digits, so this never says which comment was answered.
 */
function written(variables: Json, { text, post, to }: { text: string; post: string; to?: Named & { thread: string } }): boolean {
  const sent = JSON.stringify(variables);
  return sent.includes(JSON.stringify(text.trim()).slice(1, -1)) && sent.includes(post) && (!to || [to.id, to.thread].some(id => sent.includes(id) || sent.includes(String(Number(id)))));
}

/** The number Instagram says the new comment answers, "" when it says there is none, and null when it does not say. */
function parent(made: Json): string | null {
  for (const field of ["parent_comment_id", "replied_to_comment_id"]) if (Object.hasOwn(made, field)) return made[field] === null ? "" : String(made[field]);
  return null;
}

export const comments: Record<string, Command<any>> = {
  /**
   * Writes a comment. The words are read back from Instagram's own box just before Post is pressed. The new comment goes
   * back with [ticket], which belongs to this one submission, so that an older one with the same words is never meant.
   */
  addComment: ({ document }: CommandContext, args: Call & { ticket: string; text: string; post: string; to?: Named & { thread: string } }) => {
    const box = field(document);
    if (!box || box.disabled || box.readOnly || box.getAttribute("aria-disabled") === "true") throw new Error("The comment box is unavailable");
    const { to } = args;
    const answer = () => { const found = to && commentRow(document, to.id); return found ? words(found, "Reply") : null; };
    const reply = answer();
    if (to && !reply) throw new Error("The comment is not on the page");
    // The box names only a person. It has to be free of an earlier answer to the same one, so that this press is what set it.
    if (to && answers(document) === to.handle) throw new Error("The comment box already answers this person");
    if (!to && answers(document)) throw new Error("The comment box still answers someone");
    const first = reply ? [{ op: "click" as const, target: locate(reply) }] : [];
    return {
      steps: [...first, { op: "fill", target: { css: "form textarea", strict: true }, value: args.text }, { op: "click", target: { css: 'form [role="button"],form button', text: "Post", exact: true, strict: true } }],
      guard: (element: Element | null, completed: number) => {
        const current = field(document);
        if (!current || current !== box || current.disabled || current.readOnly || current.getAttribute("aria-disabled") === "true") return false;
        if (completed < first.length) return !!element && answer() === element;
        // A desktop does not say whom the box answers. It puts the name in the box, which the words then replace.
        if (completed < first.length + 1) return !to || !isDesk() || !!field(document)?.value.startsWith(`@${to.handle}`);
        if (field(document)?.value !== args.text || !isDesk() && answers(document) !== (to?.handle ?? "")) return false;
        begin({ ...pick(args), question: /PostCommentInput\w*Mutation$/, names: variables => written(variables, args), proof: reply => {
          const made = reply.data?.xig_comment_create?.comment;
          const row = made && read(made);
          if (row) info("said", { ...row.data, ticket: args.ticket, parent: parent(made) });
          return !!made?.pk;
        } });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  setCommentLiked: ({ document }: CommandContext, args: Call & { id: string; on: boolean }) => {
    const found = commentHeart(document, args.id);
    if (!found) throw new Error("The comment is not on the page");
    if (found.on === args.on) return { satisfied: true };
    return {
      steps: [{ op: "click", target: locate(found.element) }],
      guard: (element: Element | null) => {
        const now = commentHeart(document, args.id);
        if (!element || now?.element !== element || now.on === args.on) return false;
        begin({ ...pick(args), question: args.on ? /CommentLikeMutation$/ : /CommentUnlikeMutation$/, names: variables => mentions(variables, args.id), proof: made(args.on ? /comment_like$/ : /comment_unlike$/, typed(`XIGComment${args.on ? "Like" : "Unlike"}MutationResponse`)) });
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

/** The same on the second page, where every comment shows its number. The phone layout also leaves out one that is pinned on the reader's own post. */
export const deskComments: Record<string, Command<any>> = {
  deskSay: comments.addComment!,
  deskHeart: comments.setCommentLiked!,
  deskReplies: comments.openReplies!,
};
