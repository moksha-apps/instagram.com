import { entries } from "./embedded.ts";

/** The signed-in account, never the author of something the page shows. */
export interface Viewer {
  id: string;
  handle: string;
  name: string;
  avatar: string;
}

const ORIGIN = "https://www.instagram.com";
let known: Viewer | null = null;

/** The account of the session, before the page has said more about it. */
export const cookieOwner = (doc: Document) => /(?:^|; )ds_user_id=(\d{1,20})(?:;|$)/.exec(doc.cookie)?.[1] ?? "";

/** The definition Instagram writes into each document it sends. It lasts for the document, so it is read once. */
function defined(doc: Document): Viewer | null {
  if (known) return known;
  for (const [name, , value] of entries(doc, "PolarisViewer", "define")) {
    const data = value?.data;
    if (name !== "PolarisViewer" || !/^\d{1,20}$/.test(value?.id ?? "") || data?.id !== value.id) continue;
    if (!/^[\w.]{1,30}$/.test(data.username ?? "")) continue;
    return known = { id: value.id, handle: data.username, name: String(data.full_name ?? "").slice(0, 80), avatar: String(data.profile_pic_url_hd || data.profile_pic_url || "") };
  }
  return null;
}

/**
 * The signed-in account, `false` while Instagram asks the person to sign in, and `null` when the page says too little
 * or contradicts itself. The cookie only shows a conflict: the page may be older than a change of account.
 */
export function viewer(doc: Document): Viewer | false | null {
  if (doc.location?.origin !== ORIGIN || doc.readyState === "loading") return null;
  const cookie = cookieOwner(doc);
  const current = defined(doc);
  if (!current) return cookie ? null : false;
  if (!cookie) return false;
  return cookie === current.id ? current : null;
}

/** The value the host compares for account proof. */
export function account(doc: Document): string | false | null {
  const current = viewer(doc);
  return current ? current.id : current;
}
