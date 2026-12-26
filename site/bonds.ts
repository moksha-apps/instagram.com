import type { Command, CommandContext } from "@moksha/page";
import { followButton, header, isHolder, locate, mentions } from "./dom.ts";
import { begin, became, made, mark, names, pick, settled, type Call } from "./evidence.ts";
import type { Json } from "./values.ts";

/** A private account gets a request first, which counts as following here. */
export const followed = (on: boolean) => (reply: Json) => became("following", on)(reply) || on && became("outgoing_request", true)(reply);

/** What can be set for a person in one of the panels of their profile. Following ends there too, though it starts on the profile itself. */
type Kind = "follow" | "close" | "favorite" | "posts" | "stories" | "restrict" | "block";
interface Tie extends Call { id: string; handle: string; kind: Kind; on: boolean }

const BUTTON = '[role="button"],button';
const said = (element: Element) => element.textContent?.trim() ?? "";
const shown = (doc: Document) => [...doc.querySelectorAll(BUTTON)].filter(element => element.getBoundingClientRect().width > 0);

/** The row that sets [kind], and what it is now. A panel that is not open has none. */
function row(doc: Document, kind: Kind): { element: Element; on: boolean } | null {
  const all = shown(doc);
  const find = (on: RegExp, off: RegExp, inside = "") => {
    const element = all.findLast(one => (on.test(said(one)) || off.test(said(one))) && (!inside || one.closest(inside)));
    return element ? { element, on: on.test(said(element)) } : null;
  };
  switch (kind) {
    case "follow": return find(/^Unfollow$/, /^$(?!)/);
    case "close": return find(/^Close friend/, /^Add to close friends/);
    case "favorite": return find(/^Remove from favorites/, /^Add to favorites/);
    case "restrict": return find(/^Unrestrict$/, /^Restrict$/, '[role="dialog"]');
    case "block": return find(/^Unblock$/, /^Block$/, '[role="dialog"]');
    default: {
      const name = kind === "posts" ? "Posts" : "Stories";
      const element = all.find(one => said(one) === name && one.querySelector('input[role="switch"]'));
      const box = element?.querySelector<HTMLInputElement>('input[role="switch"]');
      return element && box ? { element, on: box.checked } : null;
    }
  }
}

const unblock = (doc: Document, handle: string) => [...header(doc, handle)?.querySelectorAll(BUTTON) ?? []].find(one => said(one) === "Unblock") ?? null;

/** What it is now for [id], or null while the page does not show it, or shows somebody else. */
export function tieNow(doc: Document, kind: string, id: string, handle: string): boolean | null {
  if (!theirs(doc, { id, handle })) return null;
  // A block shows without opening a panel: Unblock stands in place of Follow. Only "blocked" takes Follow as its absence.
  if ((kind === "block" || kind === "blocked") && unblock(doc, handle)) return true;
  if (kind === "blocked") return followButton(doc, handle) ? false : null;
  return Object.hasOwn(QUESTIONS, kind) ? row(doc, kind as Kind)?.on ?? null : null;
}

/** The page is the profile of exactly this person. */
const theirs = (doc: Document, { id, handle }: { id: string; handle: string }) => isHolder(handle, id) && !!header(doc, handle);

/** What the answer to each has to say. */
const PROOFS: Record<Kind, (on: boolean, id: string) => (reply: Json) => boolean> = {
  follow: followed,
  close: on => became("is_bestie", on),
  favorite: on => became("is_feed_favorite", on),
  posts: on => became("muting", on),
  stories: on => became("is_muting_reel", on),
  restrict: on => became("is_restricted", on),
  block: (on, id) => made(on ? /_block_many$/ : /unblock/, names(id)),
};
/** The question that makes each change, on and then off. */
const QUESTIONS: Record<Kind, [RegExp, RegExp]> = {
  follow: [/[^n]FollowMutation$/, /UnfollowMutation$/],
  close: [/SetBestiesMutation$/, /SetBestiesMutation$/],
  favorite: [/UpdateFeedFavoritesMutation$/, /UpdateFeedFavoritesMutation$/],
  posts: [/MutePostsMutation$/, /UnmutePostsMutation$/],
  stories: [/MuteStoryMutation$/, /UnmuteStoryMutation$/],
  restrict: [/RestrictMutation$/, /UnrestrictMutation$/],
  block: [/BlockManyMutation$/, /Unblock\w*Mutation$/],
};

export const bonds: Record<string, Command<any>> = {
  /**
   * One step on the way to the panel that has the row for a change: behind Following, or behind the dots, and for muting
   * one panel further. A page that was just loaded shows its buttons before they work, so a step may have to be repeated.
   */
  openTie: ({ document }: CommandContext, args: Tie) => {
    if (!theirs(document, args)) throw new Error("The profile is not on the page");
    const { kind } = args;
    if (row(document, kind)) return { satisfied: true };
    const behind = kind === "restrict" || kind === "block";
    const mute = () => kind === "posts" || kind === "stories" ? shown(document).findLast(one => said(one).startsWith("Mute")) : undefined;
    const further = mute();
    const first = further ?? (behind ? header(document, args.handle)?.querySelector('svg[aria-label="Options"]')?.closest(BUTTON) : followButton(document, args.handle)?.element);
    const word = kind === "follow" ? /^(Following|Requested)/ : /^Following/;
    if (!first || !behind && !further && !word.test(said(first))) throw new Error("The button is not on the page");
    const end = Date.now() + 3_500;
    return {
      steps: [{ op: "click", target: locate(first) }],
      // The button may have turned back into Follow since, and pressing that would follow them anew.
      guard: (element: Element | null) => !!element && theirs(document, args)
        && (behind || !!further || followButton(document, args.handle)?.element === element && word.test(said(element))),
      until: () => {
        const there = !!row(document, kind);
        if (!there && (further || !mute()) && Date.now() < end) return false;
        mark(args, there);
        return true;
      },
      deadlineMs: 10_000,
    };
  },

  /** Makes the change in the open panel. Someone blocked has no such panel, only a button in place of Follow. */
  setTie: ({ document }: CommandContext, args: Tie) => {
    const { kind, on } = args;
    const back = kind === "block" && !on ? unblock(document, args.handle) : null;
    const now = back ? { element: back, on: true } : row(document, kind);
    if (!now || !theirs(document, args)) throw new Error("The change is not on the page");
    if (now.on === on) return { satisfied: true };
    const next = kind === "block" ? { css: '[role="dialog"] button', text: on ? "Block" : "Unblock", exact: true, nth: -1 }
      : kind === "restrict" && on ? { css: BUTTON, text: "Restrict Account", exact: true, nth: -1 }
      // What is muted is only sent on the way back out of the panel.
      : kind === "posts" || kind === "stories" ? { css: BUTTON, text: "Back", exact: true, nth: -1 } : null;
    const steps = [{ op: "click" as const, target: locate(now.element) }, ...(next ? [{ op: "click" as const, target: next, timeoutMs: 5_000 }] : [])];
    return {
      steps,
      guard: (element: Element | null, completed: number) => {
        if (!element || !theirs(document, args)) return false;
        if (completed === steps.length - 1) begin({ ...pick(args), question: QUESTIONS[kind][on ? 0 : 1], names: variables => mentions(variables, args.id), proof: PROOFS[kind](on, args.id) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },
};
