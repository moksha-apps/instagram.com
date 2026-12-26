import type { Command, CommandContext, Step } from "@moksha/page";
import { LAST, press, word, work } from "./desk.ts";
import type { Call } from "./evidence.ts";
import { last, type Turn } from "./shelves.ts";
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

const WEEK = 604_800_000;
/** The first moment of the week, which starts on Sunday in the calendar. */
const sunday = (at: number) => { const day = new Date(at); return new Date(day.getFullYear(), day.getMonth(), day.getDate() - day.getDay()).getTime(); };

export const planning: Record<string, Command<any>> = {
  /** Goes to the week of [at] and opens the post there. An entry says nothing about its post but the picture it shows, so the name of that [file] finds it. */
  planOpen: ({ document }: CommandContext, args: Call & { at: number; file: string }) => {
    const entry = `main [role="button"]:has(img[src*="${CSS.escape(args.file)}"])`;
    const weeks = Math.round((sunday(args.at * 1000) - sunday(Date.now())) / WEEK);
    const steps: Step[] = document.querySelector(entry) ? [] : [
      ...(document.querySelector('main [role="button"][aria-label="Previous week"]') ? [word("main", "Today")] : []),
      ...Array.from({ length: Math.max(0, Math.min(5, weeks)) }, () => press('main [role="button"][aria-label="Next week"]')),
    ];
    return work(args, [...steps, press(entry)], () => !!document.querySelector(LAST));
  },

  planSave: (_: CommandContext, args: Turn) => last(args, [word(LAST, "Save")]),
  planNow: (_: CommandContext, args: Turn) => last(args, [word(LAST, "Share"), word('[role="dialog"]', "Share now")]),
  planDelete: (_: CommandContext, args: Turn) => last(args, [word(LAST, "Delete scheduled content"), word('[role="dialog"]', "Delete")]),
};
