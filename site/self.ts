import type { PageRuntime } from "@moksha/page";
import { viewer } from "./identity.ts";

let page: PageRuntime | null = null;
let last = "";
/** [counted] says whether the number of unread chats is known. */
const badges = { activity: 0, messages: 0, counted: false };

/** The signed-in person's own name, picture and unread counts, for the bars. */
export function publishSelf(runtime: PageRuntime | null = page) {
  page = runtime;
  const current = page && viewer(page.document);
  if (!page || !current) return;
  // Let the first proven Home reuse the launch document. Never export the URL.
  const home = page.location.pathname === "/" && !page.location.search && !page.location.hash;
  const value = { ...current, ...badges, home };
  const encoded = JSON.stringify(value);
  if (encoded === last) return;
  last = encoded;
  page.feed("self").set(value);
}

export function setBadge(name: "activity", value: number) {
  badges[name] = Math.max(0, value);
  publishSelf();
}

export function setMessages(count: number, counted: boolean) {
  badges.messages = count;
  badges.counted = counted;
  publishSelf();
}

