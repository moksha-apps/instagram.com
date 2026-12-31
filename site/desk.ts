import { readBatch, type NetResponse, type PageRuntime } from "@moksha/page";
import { directAnswers } from "./direct.ts";
import { answers } from "./embedded.ts";
import { settle } from "./evidence.ts";
import { viewer } from "./identity.ts";
import { dated } from "./media.ts";
import { apiReply, question } from "./network.ts";
import { plans } from "./plans.ts";
import { savedLinks, shelves } from "./shelves.ts";
import { handlers, type Asked } from "./replies.ts";
import { accept, connect } from "./store.ts";
import { readJson, type Json } from "./values.ts";

/** The second page is laid out for a desktop. It lists the collections and shows the replies that the phone layout lacks. */
export const isDesk = () => !/Android/.test(navigator.userAgent);

export function startDesk(page: PageRuntime) {
  page.net.block({ types: ["media", "font"] });
  connect(page, true);
  // Whose page this is goes with every word of it, so that the applet can hold it against its own person.
  const publish = () => { const me = viewer(page.document); if (me) page.feed("upload").set({ me: me.id }); };
  page.net.tap(["/graphql"], response => {
    try { dated(response.sentAt, () => read(response)); } catch { console.warn("Instagram: an answer did not read"); }
  }, { requestBody: true });
  let phase = "";
  let lastGrid = "";
  const look = () => {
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
        talk(data, { variables, url: null, path: page.location.pathname });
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

/** Who and what is in a chat. */
function talk(data: Json, asked: Asked) {
  for (const [field, value] of Object.entries(data)) if (value && field in directAnswers) {
    try { handlers[field]?.(value, asked, data); } catch { console.warn("Instagram: an answer did not read"); }
  }
}

function read(response: NetResponse) {
  const url = apiReply(response.url);
  if (!url) return;
  const reply: Json | null = (() => { try { return readJson(response.body.replace(/^for \(;;\);/, "")); } catch { return null; } })();
  const { name, variables } = question(response.requestBody);
  settle(name, variables, response, reply);
  if (/Mutation$/.test(name)) return;
  if (!reply?.data) return;
  talk(reply.data, { name, variables, url, path: location.pathname });
  shelves(reply.data, variables, location.pathname);
  plans(reply.data);
}
