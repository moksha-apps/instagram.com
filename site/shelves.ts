import { post } from "./media.ts";
import { accept, type Row } from "./store.ts";
import { id, list, media, number, slim, text, type Json } from "./values.ts";

/** The reader's collections of saved posts. Only Instagram's desktop layout has them. */
const NUMBER = /\/saved\/[^/]+\/(\d{1,30})\//;

/** One of the smaller sizes, since a card shows up to four pictures. */
function cover(source: Json): string {
  const sizes = list(source.image_versions2?.candidates).filter(size => media(size.url)).sort((a, b) => number(a.width) - number(b.width));
  return media((sizes.find(size => number(size.width) >= 300) ?? sizes.at(-1))?.url);
}

function shelf(node: Json): Row | null {
  // The reader's whole list and their sounds have no number. The first has a page of its own in the applet.
  const key = id(node.collection_id);
  const covers = list(node.cover_media_list).length ? list(node.cover_media_list) : list([node.cover_media]);
  return key ? { key, kind: "shelf", data: slim({ id: key, name: text(node.collection_name, 300), count: number(node.collection_media_count), covers: covers.slice(0, 4).map(cover).filter(Boolean) }) } : null;
}

let receivedFolders = false;

/** Reads what an answer says about collections, whether it was asked for or came with the page. */
export function shelves(data: Json, variables: Json, path: string) {
  const all = data.viewer?.collections_unified_with_auto_collections;
  if (all) {
    const rows = list(all.edges).map(edge => shelf(edge.node ?? {})).filter(row => row !== null);
    if (rows.length) receivedFolders = true;
    accept("shelves", { rows, append: !!variables.after, more: all.page_info?.has_next_page === true });
  }
  const one = data.fetch__MediaCollection;
  const key = id(variables.collection_id) || NUMBER.exec(path)?.[1];
  if (one?.media && key) accept(`shelf:${key}`, {
    rows: list(one.media.edges).flatMap(edge => { const data = post(edge.node); return data ? [{ key: data.id, kind: "post", data: { ...data, saved: true } }] : []; }),
    append: !!variables.after, more: one.media.page_info?.has_next_page === true,
  });
}

/** A rendered Saved grid can arrive without the structured collection list.
 * Accept only numbered links on the signed-in reader's own Saved page.
 * A thumbnail count is not a post count. An empty grid proves nothing. */
export function savedLinks(doc: Document, handle: string): Row[] {
  const base = `/${handle.toLowerCase()}/saved/`;
  if (receivedFolders || doc.location.pathname.toLowerCase() !== base) return [];
  const found = new Map<string, Row>();
  for (const a of doc.querySelectorAll<HTMLAnchorElement>('main a[href*="/saved/"]')) {
    if (a.origin !== doc.location.origin || !a.pathname.toLowerCase().startsWith(base)) continue;
    const key = /^[^/]+\/(\d{1,30})\/?$/.exec(a.pathname.slice(base.length))?.[1];
    const name = a.innerText.trim().split("\n")[0]?.trim().slice(0, 300);
    if (!key || !name || found.has(key)) continue;
    const covers = [...a.querySelectorAll("img")].map(img => media(img.currentSrc || img.src)).filter(Boolean).slice(0, 4);
    found.set(key, { key, kind: "shelf", data: { id: key, name, count: -1, covers } });
  }
  return [...found.values()];
}
