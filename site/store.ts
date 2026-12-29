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
  first: string;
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

/** Whose each handle was in the last answer of a list. */
const holders = new Map<string, Map<string, string>>();
/** Whether the last answer of list [key] gave [handle] to [id]. A row on the page shows a handle and no id, and a handle can pass to somebody else. */
export const isListed = (key: string, handle: string, id: string) => !!id && holders.get(key)?.get(handle.toLowerCase()) === id;

export const replies = (key: string) => lists.get(key)?.replies ?? 0;
export const hasMore = (key: string) => lists.get(key)?.more ?? true;

function open(key: string, first = ""): List {
  const fresh: List = { run: `${Date.now().toString(36)}-${++runs}`, batches: 0, more: true, problem: "", replies: replies(key), first, known: new Set() };
  lists.delete(key);
  lists.set(key, fresh);
  // Stories and searches come in numbers and are read once, so they go before the lists of a whole page.
  const old = lists.size > LISTS_MAX && ([...lists.keys()].find(name => name !== key && /^(story|highlight|search|thread|recipients|tiles):/.test(name)) ?? lists.keys().next().value!);
  if (old) { lists.delete(old); holders.delete(old); }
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
    page?.feed(names.rows, `${key}/${current.run}/${current.batches++}`).publish(part.map(({ key: id, ...value }) => ({ key: id, value })), { complete: true });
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

/** Adds a reply to its list, or starts the list again when the reply is a first one with other rows. */
export function accept(key: string, batch: Batch) {
  // A list with no more to come is compared whole, so a story with one more slide is a new list.
  const head = (batch.more ? batch.rows.slice(0, 3) : batch.rows).map(row => row.key).join(" ");
  const named = new Map(batch.append ? holders.get(key) : []);
  for (const { kind, data } of batch.rows) if (kind === "person" && data?.handle) named.set(String(data.handle).toLowerCase(), String(data.id));
  let current = lists.get(key);
  // A list that began with a failure has no rows either, so an empty answer has to start it anew to take the old rows away.
  const emptied = !!current && !batch.append && !batch.rows.length && !batch.more && current.more;
  if (!current || emptied || !batch.append && current.first !== head) current = open(key, head);
  else if (!batch.append) { current.replies++; current.problem = ""; holders.set(key, named); return announce(key, current); }
  holders.set(key, named);
  const fresh = batch.rows.filter(row => !current.known.has(row.key) && current.known.add(row.key));
  current.replies++;
  current.problem = "";
  // An answer with nothing new would only be asked for again.
  current.more = batch.more && (!batch.append || fresh.length > 0);
  send(key, current, fresh);
  announce(key, current);
}

export function reject(key: string, problem: string) {
  const current = lists.get(key) ?? open(key);
  current.replies++;
  current.problem = problem;
  announce(key, current);
}
