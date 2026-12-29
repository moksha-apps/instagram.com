import { readBatch, type NetResponse, type PageRuntime } from "@moksha/page";
import { owns } from "./chat.ts";
import { directAnswers } from "./direct.ts";
import { answers } from "./embedded.ts";
import { settle } from "./evidence.ts";
import { viewer } from "./identity.ts";
import { dated } from "./media.ts";
import { apiReply, question } from "./network.ts";
import { plans } from "./plans.ts";
import { shelves } from "./shelves.ts";
import { handlers, type Asked } from "./replies.ts";
import { connect } from "./store.ts";
import { UPLOADS, uploaded } from "./tray.ts";
import { type Json } from "./values.ts";

/** The second page is laid out for a desktop. It carries out one piece of work, and lists the collections, which the phone layout lacks. */
export const isDesk = () => !/Android/.test(navigator.userAgent);

/** What a chat here needs before a file can be sent in it. [chat] is the one that is ready, and [file] the last thing Instagram took for one. */
interface Ready { chat: string; file: { id: string; at: number } | null }
let state: Ready = { chat: "", file: null };
let publish = () => {};
const tell = (change: Partial<Ready>) => { state = { ...state, ...change }; publish(); };

export function startDesk(page: PageRuntime) {
  page.net.block({ types: ["media", "font"] });
  connect(page, true);
  // Whose page this is goes with every word of it, so that the applet can hold it against its own person.
  publish = () => { const me = viewer(page.document); if (me) page.feed("upload").set({ ...state, me: me.id }); };
  page.net.tap(["/graphql"], response => {
    try { dated(response.sentAt, () => read(response)); } catch { console.warn("Instagram: an answer did not read"); }
  }, { requestBody: true });
  page.net.tap(UPLOADS, response => {
    const id = uploaded(response);
    if (id) tell({ file: { id, at: Date.now() } });
  });
  let phase = "";
  const look = () => {
    const chat = /^\/direct\/t\/(\d+)\//.exec(page.location.pathname)?.[1] ?? "";
    const ready = chat && owns(page.document, chat) && page.document.querySelector('input[type="file"]') ? chat : "";
    if (ready !== state.chat) tell({ chat: ready });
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
  };
  const batch = readBatch(look, 120, 400);
  const observer = new MutationObserver(() => batch.schedule());
  page.onDocument(() => {
    look();
    observer.observe(page.document.body, { childList: true, subtree: true });
  });
}

/** What a chat needs before something can be sent in it: who and what is in it. */
function talk(data: Json, asked: Asked) {
  for (const [field, value] of Object.entries(data)) if (value && field in directAnswers) {
    try { handlers[field]?.(value, asked, data); } catch { console.warn("Instagram: an answer did not read"); }
  }
}

function read(response: NetResponse) {
  const url = apiReply(response.url);
  if (!url) return;
  const reply: Json | null = (() => { try { return JSON.parse(response.body.replace(/^for \(;;\);/, "")); } catch { return null; } })();
  const { name, variables } = question(response.requestBody);
  settle(name, variables, response, reply);
  if (/Mutation$/.test(name)) return;
  if (!reply?.data) return;
  talk(reply.data, { name, variables, url, path: location.pathname });
  shelves(reply.data, variables, location.pathname);
  plans(reply.data);
}
