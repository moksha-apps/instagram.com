import { type Command, type Step } from "@moksha/page";
import { keptNumber, locate, sole } from "./dom.ts";
import { begin, given, mark, pick, settled, type Call } from "./evidence.ts";
import { viewer } from "./identity.ts";
import { createdCollection } from "./store.ts";
import { id, type Json } from "./values.ts";

interface Edit extends Call {
  mode: "new" | "add" | "rename" | "delete";
  folder: string;
  name: string;
  posts: string[];
  tag?: string;
}

const dialog = '[role="dialog"]';
const tile = dialog + ' [role="button"]:has(span[aria-label="Saved image"])';
const field = dialog + ' input[name="collectionName"]';
const rename = dialog + ' input[aria-label="Collection name"]';
const check = 'svg[aria-label="Check"]';
const buttons = dialog + ' :is(button,[role="button"])';
const click = (css: string, text?: string): Step => ({
  op: "click", target: { css, ...(text ? { text, exact: true } : {}), strict: true }, timeoutMs: 7000,
});
const number = /^\d{1,30}$/;

function valid(doc: Document, edit: Edit) {
  const me = viewer(doc);
  if (!me || !["new", "add", "rename", "delete"].includes(edit.mode) || !edit.posts.every(pk => number.test(pk)) || new Set(edit.posts).size !== edit.posts.length) return false;
  const base = "/" + me.handle.toLowerCase() + "/saved/";
  const path = doc.location.pathname.toLowerCase();
  if (edit.mode === "new") return path === base && !edit.folder && !!edit.name.trim();
  if (edit.mode === "add" ? !edit.posts.length : edit.posts.length !== 0) return false;
  if (edit.mode === "rename" && !edit.name.trim()) return false;
  return path.startsWith(base) && number.test(edit.folder) &&
    /^[^/]+\/(\d+)\/?$/.exec(path.slice(base.length))?.[1] === edit.folder;
}

function itemKey(el: Element) {
  const fiber = Object.keys(el).find(key => key.startsWith("__reactFiber$"));
  let part = fiber && (el as unknown as Json)[fiber];
  for (let i = 0; part && i < 12; i++, part = part.return) {
    if (part.stateNode instanceof Element && part.stateNode.querySelectorAll('[aria-label="Saved image"]').length > 1) break;
    const key = String(part.key ?? "").match(/^(\d{14,30})(?:_\d+)?$/)?.[1];
    if (key) return key;
  }
  return "";
}

// A cover can be shared by several posts. Match the ID carried by the site's
// own rendered tile, then check the complete selection again before Done.
function mediaId(el: Element) {
  return itemKey(el) || keptNumber(el, /^\d{14,30}_\d{1,30}$/, 10).split("_")[0] || keptNumber(el, /^\d{14,30}$/, 8);
}

function tiles(doc: Document) {
  return [...doc.querySelectorAll(tile)];
}

let prepared: { choice: string; box: Element } | undefined;
const key = (edit: Edit) => JSON.stringify([edit.mode, edit.folder, edit.name, edit.posts, edit.tag]);

/** Open only the chooser or editor. No final button is part of this command. */
export const prepareCollection: Command<Edit> = ({ document: doc }, edit) => {
  if (!valid(doc, edit) || doc.querySelector(dialog)) throw new Error("Collection page changed");
  const fresh = edit.mode === "new";
  const label = edit.mode === "add" ? "Add from saved" : edit.mode === "rename" ? "Edit collection" : "Delete collection";
  const steps: Step[] = fresh ? [
    { op: "click", target: { css: 'main [role="button"]', text: "New Collection", strict: true }, timeoutMs: 9000 },
    { op: "fill", target: { css: field, strict: true }, value: edit.name },
    click(buttons, "Next"),
  ] : [
    click('main button:has(svg[aria-label="Edit options"])'),
    click(buttons, label),
  ];
  return {
    steps,
    guard: (el: Element | null, done: number) => !!el && valid(doc, edit) && (!fresh || done !== 2 ||
      sole(doc.querySelectorAll<HTMLInputElement>(field))?.value === edit.name),
    until: () => {
      if (!valid(doc, edit)) return false;
      const first = edit.mode === "rename" ? doc.querySelector(rename)
        : edit.mode === "delete" ? [...doc.querySelectorAll(buttons)].find(el => el.textContent?.trim() === "Delete")
        : tiles(doc)[0];
      const box = first?.closest(dialog);
      if (!box) return false;
      prepared = { choice: key(edit), box };
      mark(edit);
      return true;
    },
    deadlineMs: 16000,
  };
};

function includes(value: unknown, needle: string): boolean {
  if (value && typeof value === "object") return Object.values(value).some(part => includes(part, needle));
  return value === needle || typeof value === "string" && /^\d+_\d+$/.test(value) && value.split("_")[0] === needle;
}

/** Match the submitted selection independently of a collection whose name might itself be a number. */
function createdWith(variables: Json, name: string, expected: Set<string>) {
  const names = ["name", "collectionName", "collection_name"].flatMap(key => given(variables, key));
  if (!names.length || names.some(value => value !== name)) return false;
  const media = ["ids", "media_id", "media_ids", "mediaId", "mediaIds"]
    .flatMap(key => given(variables, key)).flat();
  if (media.length !== expected.size) return false;
  const missing = new Set(expected);
  for (const item of media) {
    const pk = typeof item === "string" ? /^(\d{1,30})(?:_\d+)?$/.exec(item)?.[1]
      : typeof item === "number" && Number.isSafeInteger(item) ? id(item) : "";
    if (!pk || !missing.delete(pk)) return false;
  }
  return missing.size === 0;
}

export function collectionReceipt(edit: Edit) {
  const pending = new Set(edit.posts);
  let adding = "";
  begin({
    ...pick(edit),
    question: /^PolarisAPI(Create|Edit|Delete)Collection\w*Mutation$/,
    names: variables => {
      if (edit.mode === "new") return createdWith(variables, edit.name, pending);
      if (!includes(variables, edit.folder)) return false;
      if (edit.mode === "rename") return includes(variables, edit.name);
      if (edit.mode === "delete") return true;
      adding = edit.posts.find(pk => includes(variables, pk)) || "";
      return pending.has(adding);
    },
    proof: ({ data }: Json) => {
      if (edit.mode === "delete") return data?.xig_media_collection_delete?.did_delete === true;
      const result = edit.mode === "new" ? data?.xig_media_collection_create :
        edit.mode === "add" ? data?.xig_media_collection_add_media : data?.xig_media_collection_edit;
      const collection = result?.collection;
      const returned = collection?.collection_id ?? collection?.id;
      if (typeof returned === "number" && !Number.isSafeInteger(returned)) return false;
      const pk = id(returned);
      if (!pk || edit.folder && pk !== edit.folder) return false;
      if (edit.mode === "add") return true;
      if ((collection.collection_name ?? collection.name) !== edit.name) return false;
      if (edit.mode === "new" && edit.tag) createdCollection(edit.tag, pk);
      return true;
    },
    part: accepted => {
      if (edit.mode !== "add") return accepted;
      if (!accepted) return edit.posts.length === 1 ? false : undefined;
      pending.delete(adding);
      return pending.size === 0 ? true : undefined;
    },
  });
}

export const editCollection: Command<Edit> = ({ document: doc }, edit) => {
  const state = prepared;
  const current = () => valid(doc, edit) && state === prepared && state?.choice === key(edit) && state.box.isConnected;
  if (!state || !current()) throw new Error("Collection changed");
  const rows = tiles(doc);
  const targets = edit.posts.map(pk => sole(rows.filter(el => mediaId(el) === pk)));
  if (targets.some(el => !el || !state.box.contains(el) || el.querySelector(check))) throw new Error("Selection unavailable");
  const steps: Step[] = targets.map(el => ({ op: "click", target: locate(el!) }));
  if (edit.mode === "rename") steps.push({ op: "fill", target: { css: rename, strict: true }, value: edit.name });
  steps.push(click(buttons, edit.mode === "delete" ? "Delete" : "Done"));
  let submitted = false;
  return {
    steps,
    guard: (el: Element | null, done: number) => {
      if (submitted || !el || !current() || !state.box.contains(el)) return false;
      if (done < targets.length) return el === targets[done] && mediaId(el) === edit.posts[done] && !el.querySelector(check);
      if (done !== steps.length - 1) return edit.mode === "rename" && el.matches(rename);
      if (edit.mode === "rename" && sole(doc.querySelectorAll<HTMLInputElement>(rename))?.value !== edit.name) return false;
      const selected = tiles(doc).filter(row => row.querySelector(check));
      if (selected.length !== edit.posts.length || edit.posts.some(pk => !selected.some(row => mediaId(row) === pk))) return false;
      submitted = true;
      collectionReceipt(edit);
      return true;
    },
    until: () => settled(edit.submissionId),
    deadlineMs: 20000,
  };
};
