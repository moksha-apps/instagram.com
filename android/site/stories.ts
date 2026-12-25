import type { Command, CommandContext } from "@moksha/page";
import { locate, storyHeart } from "./dom.ts";
import { begin, became, pick, settled, type Call } from "./evidence.ts";
import { item, person } from "./media.ts";
import { accept, type Row } from "./store.ts";
import { id, list, media, number, outside, slim, text, type Json } from "./values.ts";

/**
 * Story lists are named by who or what they belong to and not by the address, because an answer can come after the
 * page has already gone to the next person: `story:<user id>` and `highlight:<id>`.
 */
const listOf = (name: string) => name.startsWith("highlight:") ? name : `story:${name}`;
const NAME = /^(highlight:)?\d{1,30}$/;

/** Which stories a question was about. */
export function storiesAsked(variables: Json): string[] {
  const names = [variables.reel_ids_arr, variables.reel_ids, [variables.initial_reel_id]].find(names => Array.isArray(names) && names.length > 0) as unknown[] | undefined;
  return (names ?? []).map(name => text(name, 60)).filter(name => NAME.test(name));
}

/** What can be tapped on a slide. Places are parts of the picture, from its middle. One without a place of its own has none here. */
function marks(slide: Json): Json[] {
  const found: Json[] = [];
  const add = (sticker: Json, kind: string, value: Json) => {
    // Instagram gives a hidden mark exactly the middle half of the picture.
    const placed = number(sticker.width) > 0 && !(sticker.x === .5 && sticker.y === .5 && sticker.width === .5 && sticker.height === .5);
    found.push(slim({ kind, ...value, ...(placed ? { x: number(sticker.x), y: number(sticker.y), w: number(sticker.width), h: number(sticker.height), r: number(sticker.rotation) } : {}) }));
  };
  for (const sticker of list(slide.story_bloks_stickers)) {
    const handle = text(sticker.bloks_sticker?.sticker_data?.ig_mention?.username, 40);
    if (handle) add(sticker, "person", { to: handle });
  }
  for (const sticker of list(slide.story_locations)) { const place = id(sticker.location?.pk); if (place) add(sticker, "place", { to: place }); }
  for (const sticker of list(slide.story_link_stickers)) { const url = outside(sticker.story_link?.url); if (url) add(sticker, "link", { to: url }); }
  for (const sticker of list(slide.story_feed_media)) { const code = text(sticker.media_code, 40); if (code) add(sticker, sticker.product_type === "clips" ? "reel" : "post", { to: code }); }
  for (const offer of list(slide.story_cta).flatMap(offer => list(offer.links))) { const url = outside(offer.webUri); if (url) add({}, "offer", { to: url }); }
  return found.slice(0, 20);
}

function slide(source: Json): Row | null {
  const pk = id(source.pk) || text(source.id, 60).split("_")[0]!;
  const shown = item(source, 3);
  if (!pk || !shown.images && !shown.video) return null;
  const music = list(source.story_music_stickers).map(sticker => sticker.music_asset_info).find(Boolean);
  return { key: pk, kind: "slide", data: slim({
    id: pk, at: number(source.taken_at), until: number(source.expiring_at), shot: shown, marks: marks(source), liked: source.has_liked === true,
    reply: source.can_reply === true, noShare: source.can_reshare === false || source.ig_media_sharing_disabled === true, paid: source.is_paid_partnership === true,
    ai: text(source.ai_label_info?.attribution_label_text, 80), credit: text(source.reshared_story_media_author?.username, 40),
    music: music && slim({ title: text(music.title, 100), by: text(music.display_artist, 100) }),
  }) };
}

/** Files every story in an answer, and an empty list for one that was asked for and is gone. */
export function readStories(reels: Json[], variables: Json) {
  const come = new Set<string>();
  for (const reel of reels) {
    const name = text(reel.id, 60);
    if (!NAME.test(name)) continue;
    come.add(name);
    const head: Row = { key: "reel", kind: "reel", data: slim({ who: person(reel.user), seen: number(reel.seen), title: text(reel.title, 60), cover: media(reel.cover_media?.cropped_image_version?.url) }) };
    const slides = list(reel.items).map(slide).filter(row => row !== null);
    accept(listOf(name), { rows: slides.length ? [head, ...slides] : [], append: false, more: false });
  }
  // The other names in a question about many are only what may come next.
  const [first] = storiesAsked(variables);
  if (first && !come.has(first)) accept(listOf(first), { rows: [], append: false, more: false });
}

export const failedStory = (variables: Json) => { const [first] = storiesAsked(variables); return first ? listOf(first) : ""; };

const OPTIONS = '[role="dialog"][aria-label="Story options"]';
const FIELD = 'textarea[placeholder]:not([placeholder=""])';
/** The website can keep the hidden buttons of a story it showed before, ahead of those of the one on screen. */
const drawn = <T extends Element>(doc: Document, css: string) => [...doc.querySelectorAll<T & HTMLElement>(css)].find(one => one.getBoundingClientRect().width > 0) ?? null;
const at = (doc: Document, slide: string) => new RegExp(`^/stories/[\\w.]+/${slide}/`).test(doc.location.pathname);

export const stories: Record<string, Command<any>> = {
  setStoryLiked: ({ document }: CommandContext, args: Call & { id: string; on: boolean }) => {
    const found = storyHeart(document, args.id);
    if (!found) throw new Error("The story is not on the page");
    if (found.on === args.on) return { satisfied: true };
    return {
      steps: [{ op: "click", target: locate(found.element) }],
      guard: (element: Element | null) => {
        const now = storyHeart(document, args.id);
        if (!element || now?.element !== element || now.on === args.on) return false;
        begin({ ...pick(args), question: args.on ? /StoriesV\d+Like\w*LikeMutation$/ : /StoriesV\d+Like\w*UnlikeMutation$/, names: variables => JSON.stringify(variables).includes(args.id), proof: became("status", true) });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  /** The website asks once more, and only that second press deletes. It then goes to another slide, which may end this command unheard. */
  deleteStory: ({ document }: CommandContext, args: Call & { id: string }) => {
    if (!at(document, args.id)) throw new Error("The story is not on the page");
    const menu = drawn(document, '[role="button"][aria-label="Menu"], [role="button"]:has([aria-label="Menu"])');
    if (!menu) throw new Error("The story is not drawn yet");
    // One that is open already may have been opened for another slide.
    if (document.querySelector('[role="dialog"]')) throw new Error("Another dialog is open");
    return {
      steps: [
        { op: "click", target: locate(menu) },
        { op: "click", target: { css: `${OPTIONS} [role="button"]`, text: "Delete", exact: true }, timeoutMs: 6_000 },
        { op: "click", target: { css: '[role="dialog"] button', text: "Delete", exact: true }, timeoutMs: 6_000 },
      ],
      guard: (element: Element | null) => {
        if (!at(document, args.id)) return false;
        if (element?.tagName === "BUTTON" && element.textContent?.trim() === "Delete") begin({
          ...pick(args), question: /StoriesV\d+DeleteMediaMutation$/, names: variables => variables.mediaId === args.id, proof: reply => reply.data?.xdt_api__v1__create__delete?.did_delete === true,
        });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  /** Sends words, or with `quick` one of Instagram's own reactions, to whoever posted the slide. */
  replyStory: ({ document }: CommandContext, args: Call & { id: string; text: string; quick?: boolean }) => {
    if (!at(document, args.id)) throw new Error("The story is not on the page");
    const field = drawn<HTMLTextAreaElement>(document, FIELD);
    if (!field) throw new Error("The story is not drawn yet");
    return {
      steps: args.quick
        ? [{ op: "focus", target: locate(field) }, { op: "click", target: { css: '[role="button"]', text: args.text, exact: true } }]
        : [{ op: "fill", target: locate(field), value: args.text }, { op: "click", target: { css: '[role="button"]', text: "Send", exact: true } }],
      guard: (_: Element | null, completed: number) => {
        if (!at(document, args.id)) return false;
        if (completed === 0) return true;
        if (!args.quick && drawn<HTMLTextAreaElement>(document, FIELD)?.value !== args.text) return false;
        begin({ ...pick(args), question: /StoryShareReplyMutation$/, names: variables => { const sent = JSON.stringify(variables); return sent.includes(args.id) && sent.includes(JSON.stringify(args.text.trim()).slice(1, -1)); },
          proof: reply => !!reply.data?.direct_story_share_reply_with_slide_message_response?.message_id });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },
};
