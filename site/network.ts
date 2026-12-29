import type { NetResponse, PageRuntime } from "@moksha/page";
import { changed } from "./changes.ts";
import { directWrote, emptyChat } from "./direct.ts";
import { answers, routed } from "./embedded.ts";
import { denies, settle } from "./evidence.ts";
import { UPLOADS, uploaded } from "./tray.ts";
import { dated } from "./media.ts";
import { failedList, handlers, rest, unlist, type Asked } from "./replies.ts";
import { info, reject } from "./store.ts";
import { id, type Json } from "./values.ts";

/** The name and the variables of a question. Instagram sends both in a form. */
export function question(body = ""): { name: string; variables: Json } {
  const form = new URLSearchParams(body);
  let variables: Json = {};
  try { variables = JSON.parse(form.get("variables") ?? "{}") ?? {}; } catch { /* An older form has none. */ }
  return { name: form.get("fb_api_req_friendly_name") ?? "", variables };
}

function dispatch(data: Json, asked: Asked) {
  for (const [field, value] of Object.entries(data)) if (value && typeof value === "object" && Object.hasOwn(handlers, field)) {
    try { handlers[field]!(value, asked, data); } catch { console.warn("Instagram: an answer did not read"); }
  }
}

/** Tap patterns can also occur in a query. Check the final endpoint before reading any fields. */
export function apiReply(address: string): URL | null {
  const url = new URL(address, location.origin);
  if (url.origin === "https://rupload.instagram.com" && url.pathname.startsWith("/rupload_ig")) return url;
  if (url.origin !== location.origin && url.origin !== "https://i.instagram.com") return null;
  return /^\/(?:api\/v1\/|(?:api\/)?graphql(?:\/|$)|rupload_ig)/.test(url.pathname) ? url : null;
}

function read(response: NetResponse) {
  const url = apiReply(response.url);
  if (!url) return;
  const { name, variables } = question(response.requestBody);
  const asked: Asked = { name, variables, url, path: location.pathname, form: new URLSearchParams(response.requestBody) };
  let whole: any = null;
  try { whole = JSON.parse(response.body.replace(/^for \(;;\);/, "")); } catch { /* It counts as a failure below. */ }
  // An error can still hold a result, and then it is no clear no.
  const proven = settle(name, variables, response, whole);
  if (url.pathname.startsWith("/rupload_igphoto/")) return;
  const reply = response.status === 200 ? whole : null;
  asked.denied = denies(reply);
  if (/Mutation$/.test(name)) {
    if (/StoriesV\d+SeenMutation$/.test(name)) info("seen", { id: id(variables.reelMediaId), at: Date.now() });
    changed(name, variables, reply);
    directWrote(name, variables, reply, proven);
    if (/DismissItemMutation$/.test(name) && proven) unlist(variables);
    // The other answers to a change hold only parts of what they changed.
    for (const field of [...asked.denied ? [] : ["xig_comment_create", "xig_web_set_profile_picture"], "xdt_api__v1__create__delete"]) if (reply?.data?.[field]) dispatch({ [field]: reply.data[field] }, asked);
    return;
  }
  if (!reply || reply.errors && !reply.data) {
    const key = failedList(name, asked);
    if (key) reject(key, response.status === 429 ? "limit" : response.status === 200 ? "changed" : "failed");
    return;
  }
  if (name === "IGDThreadDetailQuery" && !reply.data?.get_slide_thread_nullable?.as_ig_direct_thread) emptyChat(variables);
  if (reply.data) return dispatch(reply.data, asked);
  for (const { path, read } of rest) {
    const match = path.exec(asked.url!.pathname);
    if (match) return read(reply, asked, match);
  }
}

export function startNetwork(page: PageRuntime) {
  if (!page.net.supported) return;
  page.net.tap(UPLOADS, response => {
    const id = uploaded(response);
    if (id) info("attached", { id, at: Date.now() });
  });
  const observe = (response: NetResponse) => {
    try { dated(response.sentAt, () => read(response)); } catch { console.warn("Instagram: an answer did not read"); }
  };
  page.net.tap(["/rupload_igphoto/"], observe);
  page.net.tap(["/graphql", "/api/v1/"], observe, { requestBody: true });
  page.net.tap(["/ajax/route-definition/"], response => {
    try { dated(response.sentAt, () => moved(response)); } catch { console.warn("Instagram: a page did not read"); }
  }, { requestBody: true });
}

/** Instagram sends the first answers of a page it moves to with the page itself, and does not ask for them again. */
function moved(response: NetResponse) {
  const to = new URLSearchParams(response.requestBody).get("route_url");
  if (response.status !== 200 || !to) return;
  const endpoint = new URL(response.url, location.origin);
  const destination = new URL(to, location.origin);
  if (endpoint.origin !== location.origin || !endpoint.pathname.startsWith("/ajax/route-definition/") ||
      destination.origin !== location.origin) return;
  const path = destination.pathname;
  for (const { data, variables } of routed(response.body)) dispatch(data, { variables, url: null, path });
}

/** Instagram writes its first answers into the document, where no request can be seen. */
export function readDocument(page: PageRuntime) {
  dated(performance.timeOrigin, () => { for (const { data, variables } of answers(page.document)) dispatch(data, { variables, url: null, path: page.location.pathname }); });
}

/**
 * Pictures and films are held back while the website is hidden. Its films would also take the few
 * decoders the phone has, and then the native player gets none. Its composer needs pictures, since a chosen photo is one too.
 */
export function images(page: PageRuntime, on: boolean) {
  page.net.block({ types: on ? ["media", "font"] : ["image", "media", "font"] });
}
