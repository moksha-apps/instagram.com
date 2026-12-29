import type { Json } from "./values.ts";
/** The words on Instagram's own buttons, off and then on. */
export const BUTTONS = { like: ["Like", "Unlike"], save: ["Save", "Remove"] } as const;
export type Button = keyof typeof BUTTONS;

const CODE = /^\/(?:[\w.]+\/)?(?:p|reel|reels)\/([\w-]+)/;
export const codeOf = (path: string) => CODE.exec(path)?.[1] ?? "";

/** The one element among [found], or null when there is none or more than one. Of parts inside each other that all match, the innermost counts. */
export function sole<T extends Element>(found: Iterable<T>): T | null {
  const all = [...found];
  const inner = all.filter(one => !all.some(other => other !== one && one.contains(other)));
  return inner.length === 1 ? inner[0]! : null;
}

/**
 * The article of post [code], in a list or at its own address. The address alone proves nothing: it changes a moment before the page does,
 * and in Reels it names one of several reels on the page.
 */
export function holder(doc: Document, code: string): Element | null {
  return sole([...doc.querySelectorAll("article")].filter(article => {
    const codes = [...article.querySelectorAll<HTMLAnchorElement>('a[href*="/p/"],a[href*="/reel/"]')].map(link => codeOf(link.pathname)).filter(Boolean);
    return codes.length > 0 && codes.every(one => one === code);
  }));
}

/** The button of a post and what it says now. Comments and badges have the same words on a smaller drawing. */
export function control(doc: Document, code: string, button: Button): { element: Element; on: boolean } | null {
  const [off, on] = BUTTONS[button];
  const drawing = sole([...holder(doc, code)?.querySelectorAll("svg[aria-label]") ?? []].filter(one =>
    (one.getAttribute("aria-label") === off || one.getAttribute("aria-label") === on) && Number(one.getAttribute("height")) >= 24));
  const element = drawing?.closest('[role="button"],button');
  return element ? { element, on: drawing!.getAttribute("aria-label") === on } : null;
}

/** The header that names [handle]. The page shown just before may still have its own. */
export function header(doc: Document, handle: string): Element | null {
  const wanted = handle.toLowerCase();
  if (doc.location.pathname.toLowerCase() !== `/${wanted}/`) return null;
  return sole([...doc.querySelectorAll("main header")].filter(one => [...one.querySelectorAll("h1,h2")].some(name => name.textContent?.trim().toLowerCase() === wanted)));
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
  const rows = new Set<Element>();
  for (const link of doc.querySelectorAll<HTMLAnchorElement>('a[href*="/c/"]')) {
    if (commentOf(link) !== id) continue;
    let at: Element | null = link;
    while (at && !at.querySelector('svg[aria-label="Like"],svg[aria-label="Unlike"]')) at = at.parentElement;
    if (at) rows.add(at);
  }
  // The same comment in two places leaves open which of them is meant.
  const found = rows.size === 1 ? [...rows][0]! : null;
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
  const said = (element: Element) => element.textContent?.trim() ?? "";
  const element = sole([...header(doc, handle)?.querySelectorAll("button,[role=button]") ?? []].filter(one => /^(Following|Requested)|^Follow( back)?$/i.test(said(one))));
  return element && { element, on: /^(Following|Requested)/i.test(said(element)) };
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

/** What a search field for people never stands beside: a place to write, a password or a file. */
const FORMS = 'textarea,[contenteditable="true"],[role="textbox"],input[type="password"],input[type="file"],input[type="email"],input[type="tel"]';

/**
 * Allows typing only on the page that [path] names, and only into its one search field. The field has to say itself that it searches, and
 * the form or window around it may hold nothing else to write in. Anything else on the page is left alone.
 */
export const searchField = (doc: Document, path: RegExp) => (element: Element | null) => {
  if (!path.test(doc.location.pathname)) return false;
  const shown = [...doc.querySelectorAll<HTMLInputElement>(SEARCH)].filter(field => field.getClientRects().length > 0 && !field.closest('[hidden],[aria-hidden="true"]'));
  const field = shown.length === 1 ? shown[0]! : null;
  if (!field || field !== element || field.disabled || field.readOnly) return false;
  if (![field.getAttribute("aria-label"), field.placeholder].some(name => /^Search\b/i.test(name?.trim() ?? ""))) return false;
  const around = field.closest('form,[role="search"],[role="dialog"],main,[role="main"]');
  return !!around && !around.querySelector(FORMS);
};

/** Every field that takes one line of words. */
export const SEARCH = 'input[type="text"],input[type="search"],input:not([type])';
