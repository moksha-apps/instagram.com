import type { Command, CommandContext } from "@moksha/page";
import { bonds } from "./bonds.ts";
import { chat } from "./chat.ts";
import { control, locate, scroller, type Button } from "./dom.ts";
import { comments, deskComments } from "./comments.ts";
import { compose } from "./compose.ts";
import { begin, became, made, names, pick, settled, type Call } from "./evidence.ts";
import { desk } from "./desk.ts";
import { hiding } from "./hiding.ts";
import { deskChats } from "./chats.ts";
import { nicknames } from "./nicknames.ts";
import { own } from "./own.ts";
import { people } from "./people.ts";
import { replies } from "./store.ts";
import { settings } from "./settings.ts";
import { planning } from "./plans.ts";
import { shelving } from "./shelves.ts";
import { share } from "./share.ts";
import { stories } from "./stories.ts";
import { tray } from "./tray.ts";
import type { Json } from "./values.ts";

interface Toggle extends Call { id: string; code: string; on: boolean }

/** Presses one button of one post, and records the attempt only at the moment of the press. */
function toggle(button: Button, on: RegExp, off: RegExp, proof: (on: boolean, id: string) => (reply: Json) => boolean): Command<Toggle> {
  return ({ document }: CommandContext, args: Toggle) => {
    const found = control(document, args.code, button);
    if (!found) throw new Error("The post is not on the page");
    if (found.on === args.on) return { satisfied: true };
    return {
      steps: [{ op: "click", target: locate(found.element) }],
      guard: (element: Element | null) => {
        const now = control(document, args.code, button);
        if (!element || now?.element !== element || now.on === args.on) return false;
        begin({ ...pick(args), question: args.on ? on : off, names: variables => JSON.stringify(variables).includes(args.id), proof: proof(args.on, args.id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  };
}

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

/** The button that keeps a sound says so in words, and says "Saved" afterwards. */
const keeper = (doc: Document) => [...doc.querySelectorAll('[role="button"],button')].find(element => /^(Save audio|Saved)$/.test(element.textContent?.trim() ?? "") && element.getBoundingClientRect().width > 0) ?? null;
const setAudioSaved: Command<Call & { id: string; on: boolean }> = ({ document }: CommandContext, args: Call & { id: string; on: boolean }) => {
  if (!location.pathname.includes(`/audio/${args.id}/`)) throw new Error("Another page is open");
  const kept = () => keeper(document)?.textContent?.trim() === "Saved";
  const found = keeper(document);
  if (!found) throw new Error("The page has no button for it");
  if (kept() === args.on) return { satisfied: true };
  return {
    steps: [{ op: "click", target: locate(found) }],
    guard: (element: Element | null) => {
      if (!element || element !== keeper(document) || kept() === args.on) return false;
      begin({ ...pick(args), question: /\/bookmark_music\/|\/unbookmark_music\//, names: (_, response) => decodeURIComponent(response.requestBody ?? "").includes(args.id), proof: reply => reply.payload?.success === true || reply.status === "ok" });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

export const commands: Record<string, Command<any>> = {
  ...chat,
  ...nicknames,
  ...deskChats,
  ...tray,
  ...comments,
  ...deskComments,
  ...people,
  ...bonds,
  ...stories,
  ...share,
  ...desk,
  ...planning,
  ...shelving,
  ...compose,
  ...own,
  ...hiding,
  ...settings,
  setLiked: toggle("like", /LikeMutation$/, /UnlikeMutation$/, on => became("has_liked", on)),
  setSaved: toggle("save", /SaveMutation$|SavePostMutation$/, /UnsaveMutation$|UnsavePostMutation$/, (on, id) => made(on ? /media_save$/ : /media_unsave$/, names(id))),
  setAudioSaved,
  setReposted: toggle("repost", /CreateMediaRepostMutation$/, /DeleteMediaRepost\w*Mutation$/, (on, id) => made(on ? /create_media_note/ : /delete_repost$/, names(id))),

  /** Reads nothing by itself. Its evidence says what the button of a post shows. */
  look: () => ({ satisfied: true }),

  loadMore,
  /** The same on the desktop page. */
  deskMore: loadMore,
};
