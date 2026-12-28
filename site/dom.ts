import type { Json } from "./values.ts";
/** The words on Instagram's own buttons, off and then on. */
export const BUTTONS = { like: ["Like", "Unlike"], save: ["Save", "Remove"], repost: ["Repost", "Undo repost"], share: ["Share", "Share"] } as const;
export type Button = keyof typeof BUTTONS;

const CODE = /^\/(?:[\w.]+\/)?(?:p|reel|reels)\/([\w-]+)/;
export const codeOf = (path: string) => CODE.exec(path)?.[1] ?? "";

/**
 * The article of post [code], in a list or at its own address. The address alone proves nothing: it changes a moment before the page does,
 * and in Reels it names one of several reels on the page.
 */
export function holder(doc: Document, code: string): Element | null {
  for (const article of doc.querySelectorAll("article")) {
    for (const link of article.querySelectorAll<HTMLAnchorElement>('a[href*="/p/"],a[href*="/reel/"]')) if (codeOf(link.pathname) === code) return article;
  }
  return null;
}

/** Repost says the same word when it is on. Only its drawing changes, to one with a tick. */
const TICKED = 'path[d^="M16 6.001a"]';

/** The button of a post and what it says now. Comments and badges have the same words on a smaller drawing. */
export function control(doc: Document, code: string, button: Button): { element: Element; on: boolean } | null {
  if (button === "share" && doc.location.pathname.startsWith("/stories/")) return storyButton(doc, code, "Direct");
  const [off, on] = BUTTONS[button];
  for (const drawing of holder(doc, code)?.querySelectorAll("svg[aria-label]") ?? []) {
    const label = drawing.getAttribute("aria-label");
    if (label !== off && label !== on || Number(drawing.getAttribute("height")) < 24) continue;
    const element = drawing.closest('[role="button"],button');
    if (element) return { element, on: label === on || button === "repost" && !!drawing.querySelector(TICKED) };
  }
  return null;
}

/** The header that names [handle]. The page shown just before may still have its own. */
export function header(doc: Document, handle: string): Element | null {
  const wanted = handle.toLowerCase();
  if (doc.location.pathname.toLowerCase() !== `/${wanted}/`) return null;
  return [...doc.querySelectorAll("main header")].find(one => [...one.querySelectorAll("h1,h2")].some(name => name.textContent?.trim().toLowerCase() === wanted)) ?? null;
}

const holders = new Map<string, string>();
const handles = new Map<string, string>();
/** The profile of this handle has just been answered, and it is this person’s. The last answer counts, and whoever moved to another handle no longer has the old one. */
export function holds(handle: string, id: string) {
  const name = handle.toLowerCase();
  const before = handles.get(id);
  if (before && before !== name && holders.get(before) === id) holders.delete(before);
  handles.set(id, name);
  holders.set(name, id);
}
/** Whether the profile of [handle] is still [id]'s. A handle can pass to somebody else while the applet remembers who had it. */
export const isHolder = (handle: string, id: string) => !!id && holders.get(handle.toLowerCase()) === id;

/** Whether what was asked of Instagram names exactly this number, and not a longer one that contains it. */
export const mentions = (value: unknown, id: string): boolean => value !== null && typeof value === "object"
  ? Object.values(value).some(part => mentions(part, id))
  : String(value).split(/\D+/).includes(id);

/** The number of the comment a link leads to. An answer comes after the comment it is under. */
const commentOf = (link: HTMLAnchorElement) => /\/c\/\d+\/r\/(\d+)\/$/.exec(link.pathname)?.[1] ?? /\/c\/(\d+)\//.exec(link.pathname)?.[1] ?? "";

/** The part of the page that holds comment [id], proven by its own link, and no other comment. Null when the page does not show the number. */
export function commentRow(doc: Document, id: string): Element | null {
  let found: Element | null = [...doc.querySelectorAll<HTMLAnchorElement>('a[href*="/c/"]')].find(link => commentOf(link) === id) ?? null;
  while (found && !found.querySelector('svg[aria-label="Like"],svg[aria-label="Unlike"]')) found = found.parentElement;
  return found && [...found.querySelectorAll<HTMLAnchorElement>('a[href*="/c/"]')].every(link => commentOf(link) === id)
    && found.querySelectorAll("time").length <= 1 && found.querySelectorAll('svg[aria-label="Like"],svg[aria-label="Unlike"]').length === 1 ? found : null;
}

/** The heart of comment [id] and what it says now. */
export function commentHeart(doc: Document, id: string): { element: Element; on: boolean } | null {
  const row = commentRow(doc, id);
  const drawing = row?.querySelector('svg[aria-label="Like"],svg[aria-label="Unlike"]');
  const element = drawing?.closest('[role="button"],button');
  return element && row!.contains(element) && element !== row ? { element, on: drawing!.getAttribute("aria-label") === "Unlike" } : null;
}

/** The follow button of [handle]. The people suggested below the header have the same one. */
export function followButton(doc: Document, handle: string): { element: Element; on: boolean } | null {
  for (const element of header(doc, handle)?.querySelectorAll("button,[role=button]") ?? []) {
    const word = element.textContent?.trim() ?? "";
    if (/^(Following|Requested)/.test(word)) return { element, on: true };
    if (/^Follow( back)?$/i.test(word)) return { element, on: false };
  }
  return null;
}

/** The heart under the story slide the page shows. Its address names the slide. */
export const storyHeart = (doc: Document, slide: string) => storyButton(doc, slide, "Like", "Unlike");

function storyButton(doc: Document, slide: string, off: string, on = off): { element: Element; on: boolean } | null {
  if (!new RegExp(`^/stories/[\\w.]+/${slide}/`).test(doc.location.pathname)) return null;
  const drawing = [...doc.querySelectorAll(`svg[aria-label="${off}"],svg[aria-label="${on}"]`)].filter(one => !one.closest("article") && one.getBoundingClientRect().width > 0).at(-1);
  const element = drawing?.closest('[role="button"],button');
  return element ? { element, on: on !== off && drawing!.getAttribute("aria-label") === on } : null;
}

/**
 * What the website itself keeps for a part of the page: the first thing [read] finds in the parts around [element]. Two rows can show the same words,
 * and only this says for certain whom or what each stands for. Nothing is found when the website stops keeping it, and then nothing may be pressed.
 */
export function kept(element: Element | null, read: (props: Json) => unknown, far = 200): string {
  const name = element && Object.keys(element).find(key => key.startsWith("__reactFiber$"));
  let part: Json | null = name ? (element as unknown as Json)[name] : null;
  for (; part && far > 0; part = part.return, far--) {
    const props = part.memoizedProps;
    const value = props && typeof props === "object" ? read(props) : null;
    if (typeof value === "string" && value) return value;
  }
  return "";
}

/**
 * The one number of this [shape] that the website keeps nearest to [element], for a menu or a question that names nothing in sight. It is
 * "" when the nearest part that holds any holds more than one, since then nothing says which of them is meant.
 */
export function keptNumber(element: Element | null, shape: RegExp, far = 200): string {
  const name = element && Object.keys(element).find(key => key.startsWith("__reactFiber$"));
  let part: Json | null = name ? (element as unknown as Json)[name] : null;
  for (; part && far > 0; part = part.return, far--) {
    const found = new Set<string>();
    const look = (value: unknown, deep: number) => {
      if (typeof value === "string") { if (shape.test(value)) found.add(value); }
      else if (value && typeof value === "object" && deep < 3 && !(value instanceof Node) && !("$$typeof" in value)) for (const [key, one] of Object.entries(value).slice(0, 60)) if (key !== "children") look(one, deep + 1);
    };
    look(part.memoizedProps, 0);
    if (found.size) return found.size === 1 ? [...found][0]! : "";
  }
  return "";
}

let marks = 0;

/** A locator for one element already found. A place in the page's order would name another button once the page adds or drops some. */
export function locate(element: Element) {
  // Two steps of one action may name the same element, so a mark stays.
  const mark = element.getAttribute("data-moksha") ?? String(++marks);
  element.setAttribute("data-moksha", mark);
  return { css: `[data-moksha="${mark}"]` };
}

/**
 * What scrolls the list on this page: the page itself, or the largest part that scrolls on its own. A page around such
 * a part can still move by a few points, so only one with half a screen left to scroll counts at once.
 */
export function scroller(doc: Document): Element {
  const root = doc.scrollingElement ?? doc.documentElement;
  const own = root.scrollHeight - root.clientHeight;
  if (own > root.clientHeight / 2) return root;
  let best: Element = root;
  let most = Math.max(40, own);
  for (const part of doc.querySelectorAll("div,main,section")) {
    const spare = part.scrollHeight - part.clientHeight;
    if (spare > most && /auto|scroll/.test(doc.defaultView!.getComputedStyle(part).overflowY)) { best = part; most = spare; }
  }
  return best;
}
