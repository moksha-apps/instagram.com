import type { PageRuntime } from "@moksha/page";
import type { Json } from "./values.ts";

/** One row of a list. `key` is unique within its list. */
export interface Row { key: string; kind: string; data?: Json }

export interface Batch {
  rows: Row[];
  /** The reply carries on where the one before ended. */
  append: boolean;
  more: boolean;
}

/**
 * What the page holds for one list, such as `home:home` or `comments:<id>`.
 * Kotlin reads `batches` replies in order from the `batch` feed under `<list>/<run>/<number>`.
 */
interface List {
  run: string;
  batches: number;
  more: boolean;
  problem: string;
  /** Replies seen, good or bad. The evidence that asking for more had an answer. */
  replies: number;
  known: Set<string>;
}

const LISTS_MAX = 40;
const ROWS_MAX = 60;
const BYTES_MAX = 160_000;
const lists = new Map<string, List>();
const told = new Map<string, string>();
let runs = 0;
let page: PageRuntime | null = null;
let first = true;
let names = { list: "timeline", rows: "batch" };

/** The desktop page has lists of its own, since a feed belongs to one page. */
export function connect(runtime: PageRuntime, desk = false) {
  page = runtime;
  first = !desk;
  if (desk) names = { list: "deskTimeline", rows: "deskBatch" };
}

/** Publishes one record of its own, from the first page only. The same value twice is sent once. It is always one row, so an album may lose its last pages here. */
export function info(key: string, { rest, ...value }: Json) {
  const encoded = JSON.stringify(value);
  if (told.get(key) === encoded) return;
  told.delete(key);
  told.set(key, encoded);
  if (told.size > LISTS_MAX) told.delete(told.keys().next().value!);
  if (first) page?.feed("info", key).set(value);
}

/** Whether this record was published on this page before. */
export const knows = (key: string) => told.has(key);

/** A single private desktop result. A name alone cannot identify the folder just created. */
export function createdCollection(tag: string, id: string) {
  if (!first && tag) page?.feed("deskTimeline", "createdCollection").set({ tag, id });
}

export const replies = (key: string) => lists.get(key)?.replies ?? 0;
export const hasMore = (key: string) => lists.get(key)?.more ?? true;

function open(key: string): List {
  const fresh: List = { run: `${Date.now().toString(36)}-${++runs}`, batches: 0, more: true, problem: "", replies: replies(key), known: new Set() };
  lists.delete(key);
  lists.set(key, fresh);
  // Stories and searches come in numbers and are read once, so they go before the lists of a whole page.
  const old = lists.size > LISTS_MAX && ([...lists.keys()].find(name => name !== key && /^(story|highlight|search|thread|deskThread|recipients|tiles):/.test(name)) ?? lists.keys().next().value!);
  if (old) lists.delete(old);
  return fresh;
}

function announce(key: string, { run, batches, more, problem, replies }: List) {
  page?.feed(names.list, key).set({ run, batches, more, problem, replies });
}

/** The host takes a limited amount at once, so a long reply is given in parts. */
function send(key: string, current: List, rows: Row[]) {
  let part: Row[] = [];
  let bytes = 0;
  const flush = () => {
    if (!part.length) return;
    const records = part.map(({ key: id, ...value }) => ({ key: id, value }));
    // The spare context exports one bounded batch. Pagination stays on the main page.
    if (key === "explore" && current.batches === 0 && first && page && /^\/explore\/?$/.test(page.location.pathname)) {
      page.feed("explorePreview").publish(records, { complete: true });
    }
    page?.feed(names.rows, `${key}/${current.run}/${current.batches++}`).publish(records, { complete: true });
    part = [];
    bytes = 0;
  };
  // Kotlin joins the rest of a long album to the row before it.
  const whole = rows.flatMap(row => {
    if (!row.data?.rest) return [row];
    const { rest, ...data } = row.data;
    return [{ ...row, data }, { key: `${row.key} rest`, kind: "rest", data: { items: rest } }];
  });
  for (const row of whole) {
    const size = JSON.stringify(row).length * 1.1;
    if (part.length >= ROWS_MAX || bytes + size > BYTES_MAX) flush();
    part.push(row);
    bytes += size;
  }
  flush();
}

/**
 * Adds a reply to its list. A first one starts the list again and is sent whole, also when it has the same rows as the last, since a row
 * can say something else by now, such as who may answer or share it. So the run always says when Instagram sent what is in it.
 */
export function accept(key: string, batch: Batch) {
  let current = lists.get(key);
  // The messages of a chat are live rows, so its first reply has none and says nothing about the older ones here. Any other list is empty
  // when nothing more is to come either.
  const kept = !!current && !batch.append && !batch.rows.length && (batch.more || current.known.size > 0 && key.startsWith("chat:"));
  if (!current || !batch.append && !kept) current = open(key);
  const fresh = batch.rows.filter(row => !current.known.has(row.key) && current.known.add(row.key));
  current.replies++;
  current.problem = "";
  // An answer with nothing new would only be asked for again.
  if (!kept || !current.known.size) current.more = batch.more && (!batch.append || fresh.length > 0);
  send(key, current, fresh);
  announce(key, current);
}

export function reject(key: string, problem: string) {
  const current = lists.get(key) ?? open(key);
  current.replies++;
  current.problem = problem;
  announce(key, current);
}
