import type { Command, CommandContext } from "@moksha/page";
import { holder, locate } from "./dom.ts";
import { begin, made, mark, pick, settled, typed, type Call } from "./evidence.ts";

interface Hidden extends Call { id: string; code: string; handle: string }

const BUTTON = '[role="button"],button';
const ROW = `[role="dialog"] [role="button"],[role="dialog"] button`;
const said = (element: Element) => element.textContent?.trim() ?? "";
const words = (root: ParentNode, start: string) => [...root.querySelectorAll(BUTTON)].find(element => said(element).startsWith(start)) ?? null;

/** Why the reader does not want it, in the words Instagram puts under a hidden post. */
const REASONS: Record<string, string> = { author: "Don't suggest posts from", snooze: "Snooze all suggested posts", uneasy: "This post made me uncomfortable" };

/** What stood around a post when it was hidden, and the note that took its place. The note does not say whose it is once a reason was given. */
interface Spot { handle: string; before: Element | null; after: Element | null; note: Element | null }
const SPOTS_MAX = 30;
const spots = new Map<string, Spot>();

/** The notes in place of hidden posts, each a neighbour of the posts around it. */
function notes(doc: Document): Element[] {
  const list = doc.querySelector("article")?.parentElement;
  return list ? [...list.children].filter(child => !child.matches("article") && !child.querySelector("article") && words(child, "Undo")) : [];
}

function note(doc: Document, { id, handle }: Hidden): Element | null {
  const all = notes(doc);
  const spot = spots.get(id);
  // The whole name has to be there: "ann" is also the start of "anna".
  const whose = (one: Element) => { const why = words(one, REASONS.author!); return why && said(why).slice(REASONS.author!.length).trim(); };
  const near = [spot?.note, spot?.before?.nextElementSibling, spot?.after?.previousElementSibling].find(one => one && all.includes(one) && (whose(one) ?? handle) === handle);
  // Another hidden post of the same person has a note with the same words.
  const single = !!spot && [...spots.values()].filter(other => other.handle === handle).length === 1;
  const named = single ? all.filter(one => whose(one) === handle) : [];
  return near ?? (named.length === 1 ? named[0]! : null);
}

export const hiding: Record<string, Command<any>> = {
  /**
   * The website keeps only the posts around where it is scrolled to, and the applet is usually behind that. This goes
   * up the page and then down again until the post or the note in its place is there, or all that was loaded has been
   * passed: after a reload the website may not list the post any more, and the next command finds nothing to press.
   */
  seekPost: ({ document }: CommandContext, args: Hidden) => {
    const root = document.scrollingElement ?? document.documentElement;
    const there = () => holder(document, args.code) ?? note(document, args);
    const loaded = root.scrollHeight;
    let up = true;
    let moved = 0;
    return {
      steps: there() ? [{ op: "scroll", target: locate(there()!), to: "intoView" }] : [{ op: "scroll", to: { y: Math.max(0, root.scrollTop - 2_000) } }],
      until: () => {
        if (there()) { mark(args); return true; }
        if (Date.now() - moved < 150) return false;
        if (!up && root.scrollTop + root.clientHeight >= loaded) { mark(args); return true; }
        moved = Date.now();
        if (up && root.scrollTop <= 0) up = false;
        root.scrollTop += up ? -2_000 : 2_000;
        return false;
      },
      deadlineMs: 13_000,
    };
  },

  /** Takes a suggested post out of the feed. Only those have this row in their menu. */
  hidePost: ({ document }: CommandContext, args: Hidden) => {
    const article = holder(document, args.code);
    const dots = article?.querySelector('svg[aria-label="More options"]')?.closest(BUTTON);
    if (!article || !dots) throw new Error("The post is not on the page");
    if (document.querySelector(ROW)) throw new Error("Another dialog is open");
    return {
      steps: [{ op: "click", target: locate(dots) }, { op: "click", target: { css: ROW, text: "Not interested", exact: true }, timeoutMs: 6_000 }],
      guard: (element: Element | null, completed: number) => {
        if (completed === 0) return !!element && !!holder(document, args.code)?.contains(element);
        spots.delete(args.id);
        spots.set(args.id, { handle: args.handle, before: article.previousElementSibling, after: article.nextElementSibling, note: null });
        if (spots.size > SPOTS_MAX) spots.delete(spots.keys().next().value!);
        begin({ ...pick(args), question: /HidePostHideMutation$/, names: variables => JSON.stringify(variables).includes(args.id), proof: made(/explore_report$/, typed("XDTExploreReportResponse")) });
        return true;
      },
      until: () => {
        const spot = spots.get(args.id);
        if (spot) spot.note ??= note(document, args);
        return settled(args.submissionId);
      },
      deadlineMs: 14_000,
    };
  },

  /** Says why, on the note that took the place of the post. */
  hideWhy: ({ document }: CommandContext, args: Hidden & { why: string }) => {
    const place = note(document, args);
    const start = REASONS[args.why];
    const found = place && start && words(place, start);
    if (!found) throw new Error("The note is not on the page");
    return {
      steps: [{ op: "click", target: locate(found) }],
      guard: (element: Element | null) => {
        if (element !== found) return false;
        begin({ ...pick(args), question: /HidePostHideMutation$/, names: variables => JSON.stringify(variables).includes(args.id), proof: made(/explore_report$/, typed("XDTExploreReportResponse")) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  /** Brings a hidden post back. */
  showPost: ({ document }: CommandContext, args: Hidden) => {
    if (holder(document, args.code)) return { satisfied: true };
    const place = note(document, args);
    const found = place && words(place, "Undo");
    if (!found) throw new Error("The note is not on the page");
    return {
      steps: [{ op: "click", target: locate(found) }],
      guard: (element: Element | null) => {
        if (element !== found) return false;
        begin({ ...pick(args), question: /HidePostUnhideMutation$/, names: variables => JSON.stringify(variables).includes(args.id), proof: made(/explore_report_undo$/, typed("XDTExploreReportResponse")) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },
};
