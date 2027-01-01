import { readBatch, type NetResponse, type PageRuntime } from "@moksha/page";
import { directAnswers } from "./direct.ts";
import { answers, routed } from "./embedded.ts";
import { denies, settle } from "./evidence.ts";
import { viewer } from "./identity.ts";
import { dated } from "./media.ts";
import { apiReply, question } from "./network.ts";
import { plans } from "./plans.ts";
import { savedLinks, shelves } from "./shelves.ts";
import { handlers, readReplies, type Asked } from "./replies.ts";
import { accept, connect } from "./store.ts";
import { readJson, type Json } from "./values.ts";

/** The second page is laid out for a desktop. It lists the collections and shows the replies that the phone layout lacks. */
export const isDesk = () => !/Android/.test(navigator.userAgent);

export function startDesk(page: PageRuntime, gate: () => void) {
  page.net.tap(["/ajax/route-definition/"], response => {
    const url = new URL(response.url);
    if (url.origin !== page.location.origin || !url.pathname.startsWith("/ajax/route-definition/") || response.status !== 200) return;
    dated(response.sentAt, () => {
      for (const { data, variables } of routed(response.body)) stories(data, variables);
    });
  });
  connect(page, true);
  // Whose page this is goes with every word of it, so that the applet can hold it against its own person.
  const publish = () => { const me = viewer(page.document); if (me) page.feed("upload").set({ me: me.id }); };
  page.net.tap(["/graphql"], response => {
    try { dated(response.sentAt, () => read(response, page)); } catch { console.warn("Instagram: an answer did not read"); }
  }, { requestBody: true });
  let phase = "";
  let lastGrid = "";
  const look = () => {
    gate();
    const current = viewer(page.document);
    const next = current ? "ready" : current === false ? "signin" : "pending";
    if (next !== phase) {
      page.feed("deskSession").set({ phase: phase = next });
      if (current) publish();
    }
    if (current) dated(performance.timeOrigin, () => {
      for (const { data, variables } of answers(page.document)) {
        shelves(data, variables, page.location.pathname);
        plans(data);
        stories(data, variables);
        discussions(data, { variables, url: null, path: page.location.pathname });
      }
    });
    if (current && page.location.pathname.toLowerCase() === `/${current.handle.toLowerCase()}/saved/`) {
      const rows = savedLinks(page.document, current.handle);
      const grid = JSON.stringify(rows.map(row => [row.key, row.data?.name]));
      if (rows.length && grid !== lastGrid) {
        lastGrid = grid;
        accept("shelves", { rows, append: false, more: false });
      }
    }
  };
  const batch = readBatch(look, 120, 400);
  const observer = new MutationObserver(() => batch.schedule());
  page.onDocument(() => {
    look();
    observer.observe(page.document.body, { childList: true, subtree: true });
  });
}

/** Only direct threads and exact comment reply connections belong here. */
function discussions(data: Json, asked: Asked) {
  if (data.fetch__XIGComment) readReplies(data.fetch__XIGComment, asked, true);
  for (const [field, value] of Object.entries(data)) if (value && field in directAnswers) {
    try { handlers[field]?.(value, asked, data); } catch { console.warn("Instagram: an answer did not read"); }
  }
}

function stories(data: Json, variables: Json) {
  for (const key of ["xdt_api__v1__feed__reels_media", "xdt_api__v1__feed__reels_media__connection"]) {
    if (data?.[key]) handlers[key]?.(data[key], { variables, url: null, path: location.pathname }, data);
  }
}

function read(response: NetResponse, page: PageRuntime) {
  const url = apiReply(response.url);
  if (!url) return;
  const reply: Json | null = (() => { try { return readJson(response.body.replace(/^for \(;;\);/, "")); } catch { return null; } })();
  const { name, variables } = question(response.requestBody);
  settle(name, variables, response, reply);
  if (/StoriesV\d+SeenMutation$/.test(name)) {
    page.feed("deskTimeline", "seen").set({ id: String(variables.reelMediaId), at: Date.now() });
  }
  if (/Mutation$/.test(name)) return;
  if (!reply?.data) return;
  const denied = response.status !== 200 || !!reply.data.fetch__XIGComment && denies(reply);
  discussions(reply.data, { name, variables, url, path: location.pathname, denied });
  stories(reply.data, variables);
  shelves(reply.data, variables, location.pathname);
  plans(reply.data);
}
