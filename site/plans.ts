import { accept, type Row } from "./store.ts";
import { id, list, media, number, slim, text, type Json } from "./values.ts";

/** Posts and reels that wait for the time the reader chose. Instagram has them only in its desktop layout, on a calendar. */

/** A row changes with its time and its words, and only a list with other keys counts as a new one. */
const sum = (words: string) => [...words].reduce((sum, letter) => (sum * 31 + letter.codePointAt(0)!) | 0, 7).toString(36);

function plan(node: Json): Row | null {
  const key = id(node.id);
  const post = node.media ?? {};
  const at = number(node.scheduled_publish_time);
  if (!key || !at) return null;
  const inner = list(node.carousel_children);
  const pictures = (post.image_versions2 ?? inner[0]?.image_versions2 ?? inner[0]?.media?.image_versions2)?.candidates;
  const sizes = list(pictures).filter(size => media(size.url)).sort((a, b) => number(a.width) - number(b.width));
  const caption = text(node.caption_text, 2_200);
  return { key: `${key} ${at} ${sum(caption)}`, kind: "plan", data: slim({
    id: key, at, caption, film: post.product_type === "clips", count: inner.length,
    cover: media((sizes.find(size => number(size.width) >= 300) ?? sizes.at(-1))?.url),
  }) };
}

/** Reads what waits. Instagram gives the whole list at once. */
export function plans(data: Json) {
  const all = data.viewer?.xdt_user?.all_scheduled_ig_content;
  if (Array.isArray(all)) accept("planned", { rows: all.map(plan).filter(row => row !== null), append: false, more: false });
}
