import type { Command, CommandContext } from "@moksha/page";
import { chat } from "./chat.ts";
import { bookmark, locate, mentions, scroller } from "./dom.ts";
import { comments, deskComments } from "./comments.ts";
import { begin, mark, pick, settled, type Call } from "./evidence.ts";
import { nicknames } from "./nicknames.ts";
import { people } from "./people.ts";
import { replies } from "./store.ts";

interface Save extends Call { id: string; code: string; on: boolean }

/** How long the bookmark has to stand the new way. Instagram may turn it before its server has answered, and back after a no. */
const HOLDS = 1_500;

/**
 * Presses the bookmark of the one post whose own page this is. The press belongs to one tap of the reader: it is good for this post, this person
 * and this direction, and is spent before the click goes out, so nothing can press twice for it. Only the bookmark itself confirms the change, by
 * standing the other way on that same page. From the answers of Instagram only a clear no is taken.
 */
const setSaved: Command<Save> = ({ document }: CommandContext, args: Save) => {
  const found = bookmark(document, args.code);
  if (!found) throw new Error("The post is not on its own page");
  if (found.on === args.on) return { satisfied: true };
  let spent = false;
  let since = 0;
  return {
    steps: [{ op: "click", target: locate(found.element) }],
    guard: (element: Element | null) => {
      const now = bookmark(document, args.code);
      if (spent || !element || now?.element !== element || now.on === args.on) return false;
      spent = true;
      begin({ ...pick(args), question: args.on ? /SaveMutation$|SavePostMutation$/ : /UnsaveMutation$|UnsavePostMutation$/, names: variables => mentions(variables, args.id), proof: () => false });
      return true;
    },
    until: () => {
      if (settled(args.submissionId)) return true;
      if (!spent || bookmark(document, args.code)?.on !== args.on) { since = 0; return false; }
      since ||= Date.now();
      if (Date.now() - since < HOLDS) return false;
      mark(args);
      return true;
    },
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
  ...nicknames,
  ...comments,
  ...deskComments,
  ...people,
  setSaved,

  /** Reads nothing by itself. Its evidence says what the page shows, see `pageEvidence`. */
  look: () => ({ satisfied: true }),

  loadMore,
  /** The same on the desktop page. */
  deskMore: loadMore,
};
