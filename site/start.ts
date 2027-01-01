import { feed, readBatch, type PageRuntime } from "@moksha/page";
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
  explorePreview: feed({ max: 60 }),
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
  /** Whose the desktop page is. The applet holds it against its own person. */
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

/** The one address whose pictures may load, and until when. A new document starts without. */
let allowed = { path: "", until: 0 };
let gate = () => {};

/**
 * Instagram counts a slide as seen when its picture loads. So pictures load at the address of the slide that the reader has in front of
 * them and nowhere else: neither on the slide that Instagram goes on to, nor at a story whose slides are only being asked for.
 */
export function pictures({ path, ms }: { path: string; ms: number }) {
  if (path && !/^\/stories\/[\w.]+\/\d+\/$/.test(path) || !(ms >= 0 && ms <= 60_000)) throw new Error("Not a slide");
  allowed = { path, until: path ? Date.now() + ms : 0 };
  gate();
  if (path) setTimeout(() => gate(), ms);
  return true;
}

/** Runs once per document. Instagram keeps the document on its own moves, so this lasts for the visit. */
export function start(page: PageRuntime) {
  if (page.location.origin !== "https://www.instagram.com") return;
  let open = false;
  if (isDesk()) {
    // A hidden Story must never advance the site's seen state for the next slide.
    page.net.holdMedia(true);
    gate = () => {
      const now = page.location.pathname.includes("/saved/") || !!allowed.path && page.location.pathname === allowed.path && Date.now() < allowed.until;
      if (now !== open) images(page, open = now);
    };
    images(page, false);
    gate();
    return startDesk(page, gate);
  }
  connect(page);
  let still = false;
  images(page, open);
  page.net.holdMedia(true);
  startNetwork(page);
  startDirect(page);

  gate = () => {
    const now = !!allowed.path && page.location.pathname === allowed.path && Date.now() < allowed.until;
    if (now !== open) images(page, open = now);
  };

  let phase = "";
  const look = () => {
    gate();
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
