import type { Command, CommandContext } from "@moksha/page";
import { prepareCollection, editCollection } from "./collection.ts";
import { change } from "./changes.ts";
import { chat } from "./chat.ts";
import { findShareRecipient, selectShareRecipient, share } from "./share.ts";
import { bookmark, locate, postControl, scroller } from "./dom.ts";
import { comments, deskComments } from "./comments.ts";
import { already, begin, pick, settled, type Call } from "./evidence.ts";
import { nicknames } from "./nicknames.ts";
import { people } from "./people.ts";
import { replies } from "./store.ts";

interface Toggle extends Call { id: string; code: string; on: boolean }

/** Only a matching answer confirms a press. A drawing can change before the server refuses. */
const toggle = (kind: "like" | "save" | "repost"): Command<Toggle> => ({ document }, args) => {
  const found = postControl(document, args.code, kind);
  if (!found || args.target !== `${kind} ${args.code}` || !/^\d{1,30}$/.test(args.id)) throw new Error("The post is not on its own page");
  if (found.on === args.on) return already(args);
  const { question, proof } = change(kind, args.on);
  const editor = kind === "repost" && !args.on && "editor" in found ? found.editor : null;
  const modal = '[role="presentation"],[role="dialog"],[role="alertdialog"]';
  const existing = editor ? new Set(document.querySelectorAll(modal)) : null;
  let spent = false;
  return {
    // The bare click has no pointer coordinates. Give the filled heart one tap at its centre.
    steps: editor ? [
      { op: "click", target: locate(editor) },
      { op: "click", target: { css: `:is(${modal}) :is(button,[role="button"])`, text: "Delete", strict: true, exact: true },
        timeoutMs: 3000, force: true },
    ] : [{ op: "click", target: locate(found.element), ...(kind === "like" && !args.on ? { gesture: "tap" } : {}) }],
    guard: (element: Element | null, completed: number) => {
      if (spent || !element) return false;
      if (editor && completed === 1) {
        // Opening the sheet hides the article from accessibility. Recheck its
        // address, links and original nodes without treating it as tappable.
        const article = bookmark(document, args.code)?.element.closest("article");
        if (!article?.contains(editor) || !article.contains(found.element)) return false;
        // The mobile sheet can clip Delete underneath Add. Only activate the
        // unique removal control inside the newly opened own-repost sheet.
        const sheet = element.closest(modal);
        if (!sheet || existing?.has(sheet) || sheet.contains(found.element) ||
            sheet.closest('[hidden],[aria-hidden="true"]') || element.textContent?.trim() !== "Delete" ||
            ![...sheet.querySelectorAll("span,div")].some(node => /^You reposted this\.?$/i.test(node.textContent?.trim() ?? ""))) return false;
      } else {
        const now = postControl(document, args.code, kind);
        if (completed || now?.element !== found.element || now.on === args.on) return false;
        if (editor) return element === editor && "editor" in now && now.editor === editor;
        if (element !== found.element) return false;
      }
      spent = true;
      begin({ ...pick(args), question, names: variables => String(variables.input?.media_id ?? variables.media_id ?? "").split("_")[0] === args.id, proof: proof(args.id) });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

/**
 * Lets the website ask for its own next batch, by reaching the end of its list. The website watches a marker there,
 * and misses it when the list was already at its end. So the list is moved off its end and back until it answers.
 */
const loadMore: Command<Call & { list: string }> = ({ document }: CommandContext, args: Call & { list: string }) => {
  const before = replies(args.list);
  const list = scroller(document);
  const page = list === (document.scrollingElement ?? document.documentElement);
  let nudged = Date.now();
  let away = false;
  return {
    steps: [{ op: "scroll", to: "end", ...(page ? {} : { target: locate(list) }) }],
    until: () => {
      if (replies(args.list) > before) return true;
      const list = scroller(document);
      if (away) { list.scrollTop = list.scrollHeight; away = false; }
      else if (Date.now() - nudged > 1_000) { list.scrollTop = Math.max(0, list.scrollTop - 1_200); nudged = Date.now(); away = true; }
      return false;
    },
    deadlineMs: 13_000,
  };
};

export const commands: Record<string, Command<any>> = {
  ...chat,
  prepareCollection,
  editCollection,
  findShareRecipient,
  selectShareRecipient,
  share,
  ...nicknames,
  ...comments,
  ...deskComments,
  ...people,
  setPostSaved: toggle("save"),
  setLiked: toggle("like"),
  setReposted: toggle("repost"),

  /** Reads nothing by itself. Its evidence says what the page shows, see `pageEvidence`. */
  look: () => ({ satisfied: true }),

  loadMore,
  /** The same on the desktop page. */
  deskMore: loadMore,
};
