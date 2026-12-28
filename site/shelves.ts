import type { Command, CommandContext, Step } from "@moksha/page";
import { SOON, press, tell, word, work } from "./desk.ts";
import { locate } from "./dom.ts";
import { begin, mark, pick, settled, type Call } from "./evidence.ts";
import { post } from "./media.ts";
import { accept, type Row } from "./store.ts";
import { id, list, media, number, slim, text, type Json } from "./values.ts";

/**
 * The reader's collections of saved posts. Only Instagram's desktop layout has them.
 * Several of these changes move the page to another address, which ends the command before its answer. So the answer
 * itself is told to the applet here, and the command only says that the button was pressed.
 */
export interface Shelved { /** "new", "rename", "delete", "now" or "failed", and for a planned post "time", "words" or "time words". */ did: string; /** The step this answers, as the applet named it. */ turn: string; id: string; name: string; added: number; left: number; tiles: number }
export const nothing: Shelved = { did: "", turn: "", id: "", name: "", added: 0, left: 0, tiles: 0 };
let now = nothing;
const say = (change: Partial<Shelved>) => tell({ shelf: now = { ...now, ...change } });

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

/** Reads the answer to a change. */
export function shelved(name: string, reply: Json | null) {
  const data = reply?.data ?? {};
  if (/^PolarisScheduledContent\w*Mutation$/.test(name)) {
    if (data.xig_reschedule_scheduled_ig_content?.scheduled_content) return both("time");
    return say({ did: data.xig_publish_scheduled_ig_content_now?.success === true ? "now" : data.xig_delete_scheduled_ig_content?.deleted_id ? "delete" : "failed" });
  }
  if (!/^PolarisAPI(Create|Edit|Delete)Collection\w*Mutation$/.test(name)) return;
  const { collection: made } = data.xig_media_collection_create ?? {};
  const { collection: named } = data.xig_media_collection_edit ?? {};
  if (made) say({ did: "new", id: id(made.id), name: text(made.name, 300), added: number(made.media_count) });
  else if (named) say({ did: "rename", id: id(named.id), name: text(named.name, 300) });
  else if (data.xig_media_collection_add_media?.collection) return; // The per-post receipts belong to addSelection.
  else if (data.xig_media_collection_delete?.did_delete === true) say({ did: "delete" });
  else say({ did: "failed" });
}

/** A planned post gets its new time and its new words in two answers, in any order. The applet waits for all it asked for. */
const both = (did: "time" | "words") => say({ did: now.did === "failed" ? "failed" : ["time", "words"].filter(part => part === did || now.did.includes(part)).join(" ") });

/** Reads the answer to a new caption. */
export const worded = (done: boolean) => done ? both("words") : say({ did: "failed" });

const BOX = '[role="dialog"]';
const OPTIONS = 'main button:has(svg[aria-label="Edit options"])';
const NAME = `${BOX} input[aria-label="Collection name"]`;
const FRESH = `${BOX} input[name="collectionName"]`;
const TILE = `${BOX} [role="button"]:has(span[aria-label="Saved image"])`;

const tiles = (doc: Document) => [...doc.querySelectorAll<HTMLElement>(TILE)];
const ticked = (tile: Element) => !!tile.querySelector('svg[aria-label="Check"]');
/** A tile says nothing about its post but the picture it shows, and the name of that file is the same everywhere. */
const file = (tile: Element) => /([^/?"]+)(?:\?|"|\))/.exec((tile.querySelector<HTMLElement>('[style*="background-image"]')?.style.backgroundImage ?? "").replace(/^.*\//, ""))?.[1] ?? "";

/** The menu of the collection the page shows. A second press would not open a second one, but it is covered by the first. */
const menu = (doc: Document, row: string): Step[] => {
  const shown = [...doc.querySelectorAll(`${BOX} button`)].some(button => button.textContent?.trim() === row);
  return [...(shown ? [] : [press(OPTIONS, { timeoutMs: 8_000 })]), word(BOX, row)];
};

export type Turn = Call & { turn: string };

/** Everything before the last press only opens things. That press is recorded at once, and its answer follows with [shelved]. */
export const last = (args: Turn, steps: Step[]) => ({
  steps,
  guard: (_: Element | null, completed: number) => {
    if (completed === steps.length - 1) { say({ ...nothing, turn: args.turn }); mark(args); }
    return true;
  },
  until: () => settled(args.submissionId),
  deadlineMs: 14_000,
});

type Addition = Call & { collection: string; files: string[]; posts: string[] };

/** The same thumbnail can occur twice. Stop before Done if the mapping is ambiguous or a stale tick survives. */
function sameSelection(doc: Document, button: Element | null, { collection, files, posts }: Addition) {
  const dialog = button?.closest(BOX);
  if (!dialog || NUMBER.exec(doc.location.pathname)?.[1] !== collection || !id(collection)) return false;
  if (!files.length || files.length !== posts.length || files.some(name => !name) || posts.some(pk => !id(pk))) return false;
  if (new Set(files).size !== files.length || new Set(posts).size !== posts.length) return false;
  const wanted = new Set(files);
  const selected = new Set<string>();
  for (const tile of tiles(doc)) {
    if (tile.closest(BOX) !== dialog) return false;
    const name = file(tile);
    if (ticked(tile) !== wanted.has(name) || selected.has(name)) return false;
    if (wanted.has(name)) selected.add(name);
  }
  return selected.size === wanted.size;
}

/** An add is one mutation per post. Count each requested post once, only for this destination. */
function addSelection(doc: Document, args: Addition) {
  const pending = new Set(args.posts);
  let current = "";
  return {
    steps: [word(BOX, "Done")],
    guard: (button: Element | null) => {
      if (!sameSelection(doc, button, args)) return false;
      begin({
        ...pick(args), question: /^PolarisAPIEditCollection\w*Mutation$/,
        names: variables => {
          const ids = new Set<string>();
          function collect(value: unknown) {
            if (value && typeof value === "object") Object.values(value).forEach(collect);
            else if (typeof value === "string" || Number.isSafeInteger(value)) {
              const key = /^(\d{1,30})(?:_\d+)?$/.exec(String(value));
              if (key) ids.add(key[1]!);
            }
          }
          collect(variables);
          const found = args.posts.filter(pk => ids.has(pk));
          current = found.length === 1 ? found[0]! : "";
          return pending.has(current) && ids.has(args.collection) && current !== args.collection;
        },
        proof: reply => {
          const destination = reply.data?.xig_media_collection_add_media?.collection;
          return id(destination?.collection_id ?? destination?.id) === args.collection;
        },
        part: accepted => {
          if (!accepted) return args.posts.length === 1 ? false : undefined;
          pending.delete(current);
          return pending.size ? undefined : true;
        },
      });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 20_000,
  };
}

export const shelving: Record<string, Command<any>> = {
  /** Shows everything saved, to choose from for the collection on the page. */
  shelfPick: ({ document }: CommandContext, args: Call) => work(args, menu(document, "Add from saved"), () => tiles(document).length > 0),

  /** Names a new collection and shows everything saved, to choose from for it. */
  shelfNew: ({ document }: CommandContext, args: Call & { name: string }) => work(args, [
    ...(document.querySelector(FRESH) ? [] : [{ op: "click", target: { css: 'main [role="button"]', text: "New Collection" }, timeoutMs: 8_000 } as Step]),
    { op: "fill", target: { css: FRESH }, value: args.name, ...SOON }, word(BOX, "Next"),
  ], () => tiles(document).length > 0),

  /** Ticks the posts with these picture [files] as far as they are listed, or brings more of the list. Says how many are left. */
  shelfTick: ({ document }: CommandContext, args: Turn & { files: string[] }) => {
    const wanted = tiles(document).filter(tile => args.files.includes(file(tile)) && !ticked(tile));
    const end = tiles(document).at(-1);
    if (!end) throw new Error("There is nothing to choose from");
    const before = tiles(document).length;
    const since = Date.now();
    return {
      steps: wanted.length ? wanted.slice(0, 20).map((tile): Step => ({ op: "click", target: locate(tile), ...SOON })) : [{ op: "scroll", target: locate(end), to: "intoView" } as Step],
      until: () => {
        if (!wanted.slice(0, 20).every(ticked) || !wanted.length && tiles(document).length === before && Date.now() - since < 2_500) return false;
        const there = tiles(document);
        say({ turn: args.turn, left: args.files.filter(name => !there.some(tile => file(tile) === name && ticked(tile))).length, tiles: there.length });
        mark(args);
        return settled(args.submissionId);
      },
      deadlineMs: 14_000,
    };
  },

  shelfDone: ({ document }: CommandContext, args: Turn | Addition) => "collection" in args
    ? addSelection(document, args) : last(args, [word(BOX, "Done")]),
  shelfRename: ({ document }: CommandContext, args: Turn & { name: string }) => last(args, [
    ...(document.querySelector(NAME) ? [] : menu(document, "Edit collection")),
    { op: "fill", target: { css: NAME }, value: args.name, ...SOON }, word(BOX, "Done"),
  ]),
  /** The posts in it stay saved. */
  shelfDelete: ({ document }: CommandContext, args: Turn) => last(args, [...menu(document, "Delete collection"), { op: "click", target: { css: `${BOX} button`, text: "Delete", exact: true }, ...SOON }]),
};
