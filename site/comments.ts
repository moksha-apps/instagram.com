import { formAction, type Command, type CommandContext } from "@moksha/page";
import { isDesk } from "./desk.ts";
import { commentRow, discussing, holder, locate, mentions, sole } from "./dom.ts";
import { already, begin, made, mark, pick, settled, type Call } from "./evidence.ts";
import { info, knows, replies } from "./store.ts";
import { replyId } from "./values.ts";

/**
 * A write needs the comment’s own numbered link, see `commentRow`. Unfolding and translating only read, and may find a comment by its writer, its second and its words.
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

/** The row to read from: the one with this number, or the only one with this writer, second and words. Never enough to change one. */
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

const page = (doc: Document, code: string) => /^[\w-]{1,40}$/.test(code) && doc.location.pathname === `/p/${code}/comments/`;
const field = (doc: Document) => sole(doc.querySelectorAll<HTMLTextAreaElement>("form textarea"));
const answering = (box: HTMLTextAreaElement) => /Replying to @?([\w.]+)/i.exec(box.form?.parentElement?.innerText ?? "")?.[1] ?? "";
const button = (root: Element | null, text: string) => root && sole([...root.querySelectorAll(BUTTON)].filter(one => said(one) === text && !one.closest(':disabled,[aria-disabled="true"]')));

function heart(doc: Document, code: string, id: string, thread: string) {
  if (!page(doc, code)) return null;
  const row = commentRow(doc, id, { code, thread });
  const drawing = row?.querySelector('svg[aria-label="Like"],svg[aria-label="Unlike"]');
  const element = drawing?.closest(BUTTON);
  return element && row?.contains(element) && element !== row && !element.closest(':disabled,[aria-disabled="true"]')
    ? { element, on: drawing!.getAttribute("aria-label") === "Unlike" } : null;
}

// A reply may omit the parent in its response. In that case only a named
// parent field on the matching request can establish the thread.
function parentOf(value: unknown): string[] {
  if (!value || typeof value !== "object") return [];
  return Object.entries(value).flatMap(([key, part]) =>
    /^(parent_comment_id|replied_to_comment_id|parentCommentId)$/.test(key) && part != null
      ? [String(part)] : parentOf(part));
}

interface Comment extends Call { token: string; owner: string; post: string; code: string; text: string; to?: Named & { thread: string } }

export const comments: Record<string, Command<any>> = {
  /** Re-read the entire draft and reply banner just before Post. Never overwrite someone else's draft. */
  addComment: ({ document }: CommandContext, args: Comment) => {
    const { code, text, to } = args;
    const box = field(document);
    const available = (box: HTMLTextAreaElement) => discussing(document, code, args.post) && !!box.form && !box.disabled && !box.readOnly &&
      !box.closest('[aria-disabled="true"]') && [box.placeholder, box.getAttribute("aria-label")].some(label => /^Add a comment(?:…|\.\.\.)?$/i.test(label?.trim() ?? ""));
    if (args.target !== `comment ${code}` || !box || !available(box) || !text.trim() || box.value || answering(box)) throw new Error("No empty comment field");
    const answer = () => to && button(commentRow(document, to.id, { code, thread: to.thread }), "Reply");
    const reply = answer();
    if (to && (!reply || !replyId(to.id) || !replyId(to.thread || to.id))) throw new Error("No exact reply target");
    const first = reply ? [{ op: "click", target: locate(reply) }] : [];
    const onTarget = (input: HTMLTextAreaElement) => available(input) && answering(input) === (to?.handle ?? "") &&
      (!to || !!commentRow(document, to.id, { code, thread: to.thread }));
    const post = formAction(document, "Post", text, () => field(document), input =>
      input instanceof HTMLTextAreaElement && onTarget(input));
    return {
      steps: [...first, { op: "fill", target: { css: "form textarea", strict: true }, value: text, timeoutMs: 3000 }, post.step],
      guard: (element: Element | null, completed: number) => {
        const current = field(document);
        if (!element || !current || !available(current)) return false;
        if (completed < first.length) return !current.value && !answering(current) && element === reply && answer() === element;
        if (completed === first.length) return element === current && onTarget(current) &&
          (!current.value || !!to && current.value.trim() === `@${to.handle}`);
        if (!post.accepts(element)) return false;
        const expected = to?.thread || to?.id || "";
        let parents: string[] = [];
        begin({ ...pick(args), question: /PostCommentInput\w*Mutation$/, names: variables => {
          parents = parentOf(variables);
          return mentions(variables, args.post) && (!to || mentions(variables, expected)) &&
            parents.every(parent => parent === expected) && JSON.stringify(variables).includes(JSON.stringify(text.trim()));
        }, proof: reply => {
          const created = reply.data?.xig_comment_create?.comment;
          if (!created?.pk || created.text !== text.trim() || String(created.user?.pk ?? created.user?.id) !== args.owner) return false;
          const raw = created.parent_comment_id ?? created.replied_to_comment_id;
          if (typeof raw === "number" && !Number.isSafeInteger(raw)) return false;
          if (String(raw ?? parents[0] ?? "") !== expected || !/^\d+$/.test(String(created.pk))) return false;
          info("postedComment", { token: args.token, id: String(created.pk), owner: args.owner, parent: expected,
            precise: replyId(String(created.pk)), at: Number(created.created_at) || Math.floor(Date.now() / 1000) });
          return true;
        } });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  setCommentLiked: ({ document }: CommandContext, args: Call & { id: string; code: string; thread: string; on: boolean }) => {
    const found = heart(document, args.code, args.id, args.thread);
    if (!found || args.target !== `heart ${args.code} ${args.id}`) throw new Error("No exact comment heart");
    if (found.on === args.on) return already(args);
    let spent = false;
    return {
      steps: [{ op: "click", target: locate(found.element) }],
      guard: (element: Element | null) => {
        const now = heart(document, args.code, args.id, args.thread);
        if (spent || element !== found.element || now?.element !== element || now.on === args.on) return false;
        spent = true;
        begin({ ...pick(args), question: args.on ? /CommentLikeMutation$/ : /CommentUnlikeMutation$/, names: variables => mentions(variables, args.id),
          proof: made(args.on ? /comment_like$/ : /comment_unlike$/, part => part?.__typename === `XIGComment${args.on ? "Like" : "Unlike"}MutationResponse`) });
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
  deskReplies: comments.openReplies!,
};
