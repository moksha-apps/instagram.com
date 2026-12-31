import type { Json } from "./values.ts";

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

/**
 * The bookmark of post [code] at the post's own address, and whether it is saved. The control carries no number. What ties it to the post is the
 * page: exactly this address, one article on it, and no link in that article to another post. So this reads nothing in a list, on Home or in Reels,
 * where that does not hold, and nothing when the parts around the drawing are not the ones seen on 2026-12-29.
 */
export function bookmark(doc: Document, code: string): { element: Element; on: boolean } | null {
  if (!/^[\w-]{1,40}$/.test(code) || doc.location.pathname !== `/p/${code}/`) return null;
  const articles = doc.querySelectorAll("article");
  if (articles.length !== 1 || articles[0] !== holder(doc, code)) return null;
  const drawings = articles[0]!.querySelectorAll('svg[aria-label="Save"],svg[aria-label="Remove"]');
  const element = drawings.length === 1 ? drawings[0]!.closest('[role="button"]') : null;
  const around = element?.parentElement;
  if (!element?.matches("div[tabindex]") || !around?.matches('div[role="button"][aria-disabled]') || around.getAttribute("aria-disabled") === "true") return null;
  const section = around.parentElement?.closest("div[data-visualcompletion]")?.closest("section");
  return section && articles[0]!.contains(section) ? { element, on: drawings[0]!.getAttribute("aria-label") === "Remove" } : null;
}

/** The post heart shares the bookmark's toolbar. A heart in a comment cannot stand in for it. */
export function postControl(doc: Document, code: string, kind: string) {
  const saved = bookmark(doc, code);
  if (kind === "save") return saved;
  const section = saved?.element.closest("section");
  const repost = kind === "repost";
  const hearts = section?.querySelectorAll(repost
    ? 'svg[aria-label="Repost"],svg[aria-label="Undo repost"],svg[aria-label="Remove repost"]'
    : 'svg[aria-label="Like"],svg[aria-label="Unlike"]');
  const heart = hearts?.length === 1 ? hearts[0] : null;
  const element = heart?.closest('button,[role="button"]');
  if (!heart || !element || !section?.contains(element) || element.closest(':disabled,[aria-disabled="true"],[data-polaris-long-press="true"]')) return null;
  const box = element.getBoundingClientRect();
  if (box.width <= 0 || box.height <= 0 || element.closest('[hidden],[aria-hidden="true"]')) return null;
  const label = heart.getAttribute("aria-label");
  // The toolbar keeps its label after a repost. The separate thought editor
  // with our avatar appears on this article only after creation.
  const editor = repost ? sole([...element.closest("article")!.querySelectorAll('svg[aria-label="Repost"]')]
    .filter(icon => !section.contains(icon))
    .map(icon => icon.closest('button,[role="button"]'))
    .filter((bubble): bubble is Element => {
      return !!bubble?.querySelector("img") &&
        !bubble.closest('[hidden],[aria-hidden="true"]') && bubble.getBoundingClientRect().width > 0 &&
        /^(?:Add a thought|Tag a friend)(?:…|\.\.\.)?$/i.test((bubble as HTMLElement).innerText?.trim() ?? "");
    })) : null;
  const on = repost ? label !== "Repost" || !!editor : label === "Unlike";
  const pressed = element.getAttribute("aria-pressed");
  if (repost && pressed !== null && pressed !== String(on)) return null;
  return { element, on, editor };
}

/** Whether what was asked of Instagram names exactly this number, and not a longer one that contains it. */
export const mentions = (value: unknown, id: string): boolean => value !== null && typeof value === "object"
  ? Object.values(value).some(part => mentions(part, id))
  : String(value).split(/\D+/).includes(id);

/** The number of the comment a link leads to. An answer comes after the comment it is under. */
const commentOf = (link: HTMLAnchorElement) => /\/c\/\d+\/r\/(\d+)\/(?:liked_by\/)?$/.exec(link.pathname)?.[1] ?? /\/c\/(\d+)\//.exec(link.pathname)?.[1] ?? "";

/** The part of the page that holds comment [id], proven by its own link, and no other comment. Null when the page does not show the number. */
export function commentRow(doc: Document, id: string, post?: { code: string; thread: string }): Element | null {
  const path = post && (post.thread ? `/p/${post.code}/c/${post.thread}/r/${id}/` : `/p/${post.code}/c/${id}/`);
  const rows = new Set<Element>();
  for (const link of doc.querySelectorAll<HTMLAnchorElement>('a[href*="/c/"]')) {
    const linked = commentOf(link);
    // Distinct links that collapse to the same number are ambiguous to Instagram's mobile form.
    if (post && linked && linked !== id && Number(linked) === Number(id)) return null;
    if (post?.thread && linked && linked !== post.thread && Number(linked) === Number(post.thread)) return null;
    if (linked !== id) continue;
    if (path && (link.origin !== doc.location.origin || link.pathname !== path && link.pathname !== `${path}liked_by/`)) return null;
    let at: Element | null = link;
    while (at && !at.querySelector('svg[aria-label="Like"],svg[aria-label="Unlike"]')) at = at.parentElement;
    if (at) rows.add(at);
  }
  // The same comment in two places leaves open which of them is meant.
  const found = rows.size === 1 ? [...rows][0]! : null;
  return found && [...found.querySelectorAll<HTMLAnchorElement>('a[href*="/c/"]')].every(link => commentOf(link) === id)
    && found.querySelectorAll("time").length <= 1 && found.querySelectorAll('svg[aria-label="Like"],svg[aria-label="Unlike"]').length === 1 ? found : null;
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

/** A handle can change hands. Keep only the profile identified by the current page's latest profile answer. */
let profile: { handle: string; id: string } | null = null;

export function identified(handle: string, id: string) {
  profile = { handle: handle.toLowerCase(), id };
}

export function relationship(doc: Document, handle: string, id: string) {
  const name = handle.toLowerCase();
  if (!/^[\w.]{1,30}$/.test(name) || !/^\d{1,30}$/.test(id) || doc.location.pathname.toLowerCase() !== `/${name}/` ||
      profile?.id !== id || profile.handle !== name) return null;
  const header = sole([...doc.querySelectorAll("main header")].filter(one =>
    [...one.querySelectorAll("h1,h2")].some(title => title.textContent?.trim().toLowerCase() === name)));
  if (!header) return null;
  const label = (one: Element) => (one as HTMLElement).innerText?.trim() ?? "";
  const button = sole([...header.querySelectorAll('button,[role="button"]')].filter(one =>
    /^(Follow|Follow back|Following|Requested|Unblock)$/i.test(label(one))));
  if (!button || button.closest(':disabled,[aria-disabled="true"],[hidden]')) return null;
  const text = label(button);
  if (/^Following$/i.test(text)) return { button, following: true };
  return /^(Follow|Follow back)$/i.test(text) ? { button, following: false } : null;
}

export function follow(doc: Document, handle: string, id: string, on = true, confirming = false) {
  const found = relationship(doc, handle, id);
  if (!found || found.following === on) return null;
  // A new confirmation dialog can hide the original profile, never the other way around.
  return confirming || !found.button.closest('[aria-hidden="true"]') ? found.button : null;
}

/** Reject a composer left behind during a route change. The list response names the numeric media ID. */
let discussion = { path: "", id: "" };
export function discussed(path: string, id: string) { discussion = { path, id }; }
export function discussing(doc: Document, code: string, id: string) {
  return discussion.id === id && discussion.path === `/p/${code}/comments/` && doc.location.pathname === discussion.path;
}
