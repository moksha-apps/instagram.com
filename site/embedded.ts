import { readJson } from "./values.ts";

type Entry = any[];

/**
 * The calls Instagram writes into its document as JSON: `require` holds first answers to the page's own questions and
 * `define` holds facts such as who is signed in. Only scripts that contain [mark] are read.
 */
export function* entries(doc: Document, mark: string, list: "require" | "define", skip?: WeakSet<Element>): Generator<Entry> {
  for (const script of doc.querySelectorAll('script[type="application/json"]')) {
    if (skip?.has(script)) continue;
    const text = script.textContent ?? "";
    if (!text.includes(mark)) { skip?.add(script); continue; }
    let root: any;
    try { root = readJson(text); } catch { continue; }
    skip?.add(script);
    yield* inside(root, list, 0);
  }
}

function* inside(node: any, list: "require" | "define", depth: number): Generator<Entry> {
  if (!node || typeof node !== "object" || depth > 7) return;
  if (!Array.isArray(node) && Array.isArray(node[list])) for (const entry of node[list]) if (Array.isArray(entry)) yield entry;
  for (const child of Object.values(node)) yield* inside(child, list, depth + 1);
}

const read = new WeakSet<Element>();

/** Each answer in the document that was not given out before, with the variables it was asked with when they are there. */
export function answers(doc: Document): { data: any; variables: Record<string, any> }[] {
  const asked = new Map<string, Record<string, any>>();
  const found: { id: string; data: any }[] = [];
  for (const entry of entries(doc, "RelayPreloader_", "require", read)) {
    if (entry[0] === "RelayPrefetchedStreamCache" && entry[1] === "next") {
      const data = entry[3]?.[1]?.__bbox?.result?.data;
      if (data) found.push({ id: String(entry[3][0]), data });
    } else if (JSON.stringify(entry[3] ?? null).includes('"preloaderID"')) questions(entry[3], asked, 0);
  }
  return found.map(({ id, data }) => ({ data, variables: asked.get(id) ?? {} }));
}

/**
 * The answers Instagram sends along with a page it moves to by itself. Each line is one JSON value: the page with its
 * questions comes first, then every answer under the number of its question.
 */
export function routed(body: string): { data: any; variables: Record<string, any> }[] {
  const asked = new Map<string, Record<string, any>>();
  const found: { id: string; data: any }[] = [];
  for (const line of body.split("\n")) {
    if (!line.includes('"preloaderID"') && !line.includes('"data"')) continue;
    let node: any;
    // An answer that took long has spaces in front, sent to keep the connection open.
    try { node = readJson(line.replace(/^\s*for \(;;\);/, "")); } catch { continue; }
    if (node?.result?.result?.data) found.push({ id: String(node.id), data: node.result.result.data });
    else questions(node, asked, 0);
  }
  return found.map(({ id, data }) => ({ data, variables: asked.get(id) ?? {} }));
}

function questions(node: any, into: Map<string, Record<string, any>>, depth: number) {
  if (!node || typeof node !== "object" || depth > 12) return;
  if (typeof node.preloaderID === "string" && node.variables) into.set(node.preloaderID, node.variables);
  for (const child of Object.values(node)) questions(child, into, depth + 1);
}
