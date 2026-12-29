import { followButton, header, isHolder } from "./dom.ts";
import { became } from "./evidence.ts";
import type { Json } from "./values.ts";

/** A private account gets a request first, which counts as following here. */
export const followed = (on: boolean) => (reply: Json) => became("following", on)(reply) || on && became("outgoing_request", true)(reply);

/** Whether the reader blocked [id]: Unblock stands in place of Follow in their header. Null while the page does not show it, or shows somebody else. */
export function blockedNow(doc: Document, id: string, handle: string): boolean | null {
  const top = isHolder(handle, id) ? header(doc, handle) : null;
  if (!top) return null;
  if ([...top.querySelectorAll('[role="button"],button')].some(one => one.textContent?.trim() === "Unblock")) return true;
  return followButton(doc, handle) ? false : null;
}
