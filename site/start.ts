import { feed, readBatch, type PageRuntime } from "@moksha/page";
import { whenComposing } from "./compose.ts";
import { isDesk, startDesk } from "./desk.ts";
import { startDirect } from "./direct.ts";
import { viewer } from "./identity.ts";
import { images, readDocument, startNetwork } from "./network.ts";
import { publishSelf } from "./self.ts";
import { readSettings } from "./settings.ts";
import { connect, info } from "./store.ts";
import { commentTools } from "./comment-tools.ts";

export const feeds = {
  /** Whether someone is signed in, without saying who. */
  session: feed({ shape: "value" }),
  self: feed({ shape: "value" }),
  timeline: feed({ shape: "value", keyed: true }),
  batch: feed({ keyed: true }),
  /** One record of its own, such as a profile header, under a key the reader of it chooses. */
  info: feed({ shape: "value", keyed: true }),
  /** Rows that change in place: the chats, the messages of one chat, the notes. Each time they are given whole. */
  live: feed({ keyed: true, max: 150 }),
  /** The same as `session`, for the desktop page. */
  deskSession: feed({ shape: "value" }),
  /** The same as `timeline` and `batch`, for the desktop page. */
  deskTimeline: feed({ shape: "value", keyed: true }),
  deskBatch: feed({ keyed: true }),
  /** How far a post is on its way to Instagram. */
  upload: feed({ shape: "value" }),
};

/**
 * The ring at the end of a list turns for as long as the page is open, although the app covers it, and keeps the page
 * drawing. It is left alone until someone is signed in, since Instagram's own sign-in page is shown to the reader.
 */
function quiet() {
  const style = new CSSStyleSheet();
  style.replaceSync('[data-visualcompletion="loading-state"] :is(svg,svg *){animation-play-state:paused!important}');
  document.adoptedStyleSheets.push(style);
}

/** Runs once per document. Instagram keeps the document on its own moves, so this lasts for the visit. */
export function start(page: PageRuntime) {
  if (page.location.origin !== "https://www.instagram.com") return;
  if (isDesk()) return startDesk(page);
  connect(page);
  let open = false;
  let composing = false;
  let still = false;
  images(page, open);
  whenComposing((on = true) => { composing = on; images(page, open = on); });
  page.net.holdMedia(true);
  startNetwork(page);
  startDirect(page);

  let phase = "";
  const look = () => {
    // Instagram counts a slide as seen when its picture loads. The page is at a slide's own address only while that
    // slide is on screen, so pictures are let through there and nowhere else.
    const story = composing || /^\/stories\/[\w.]+\/\d+\//.test(page.location.pathname);
    if (story !== open) images(page, open = story);
    const current = viewer(page.document);
    const next = current ? "ready" : current === false ? "signin" : "pending";
    if (next !== phase) page.feed("session").set({ phase: phase = next });
    if (!current) return;
    if (!still) { still = true; quiet(); }
    publishSelf(page);
    readDocument(page);
    readSettings(page.document);
    info("commentTools", commentTools(page.document) ?? { code: "" });
  };
  const batch = readBatch(look, 120, 400);
  const observer = new MutationObserver(() => batch.schedule());
  page.onDocument(() => {
    look();
    observer.observe(page.document.body, { childList: true, subtree: true });
  });
}
