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

/** Reads what an answer says about collections, whether it was asked for or came with the page. */
export function shelves(data: Json, variables: Json, path: string) {
  const all = data.viewer?.collections_unified_with_auto_collections;
  if (all) accept("shelves", { rows: list(all.edges).map(edge => shelf(edge.node ?? {})).filter(row => row !== null), append: !!variables.after, more: all.page_info?.has_next_page === true });
  const one = data.fetch__MediaCollection;
  const key = id(variables.collection_id) || NUMBER.exec(path)?.[1];
  if (one?.media && key) accept(`shelf:${key}`, {
    rows: list(one.media.edges).flatMap(edge => { const data = post(edge.node); return data ? [{ key: data.id, kind: "post", data: { ...data, saved: true } }] : []; }),
    append: !!variables.after, more: one.media.page_info?.has_next_page === true,
  });
}
