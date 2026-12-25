import { readBatch, type Command, type CommandContext, type NetResponse, type PageRuntime, type Step } from "@moksha/page";
import { owns } from "./chat.ts";
import { directAnswers } from "./direct.ts";
import { answers } from "./embedded.ts";
import { locate } from "./dom.ts";
import { mark, refusal, settle, settled, type Call } from "./evidence.ts";
import { viewer } from "./identity.ts";
import { dated } from "./media.ts";
import { question } from "./network.ts";
import { plans } from "./plans.ts";
import { nothing, shelved, shelves, worded, type Shelved } from "./shelves.ts";
import { failedList, handlers, type Asked } from "./replies.ts";
import { connect, reject } from "./store.ts";
import { UPLOADS, uploaded } from "./tray.ts";
import { list, number, text, type Json } from "./values.ts";

/** The second page is laid out for a desktop. It carries out one piece of work, and lists the collections, which the phone layout lacks. */
export const isDesk = () => !/Android/.test(navigator.userAgent);

/** What the applet may know of a post on its way out: the places found for it, and how far its files are. [chat] is the one that is ready for a message, and [file] the last thing Instagram took for one. */
interface Upload { query: string; places: Json[]; stage: "" | "sharing" | "done" | "failed"; at: "" | "open" | "crop" | "edit" | "last"; speech: boolean; ai: boolean; sent: number; /** Instagram itself said no to the post. After any other failure it may be there. */ refused: boolean; id: string; code: string; shelf: Shelved; chat: string; file: { id: string; at: number } | null }
let upload: Upload = { query: "", places: [], stage: "", at: "", speech: false, ai: false, sent: 0, refused: false, id: "", code: "", shelf: nothing, chat: "", file: null };
let publish = () => {};
export const tell = (change: Partial<Upload>) => { upload = { ...upload, ...change }; publish(); };

export function startDesk(page: PageRuntime) {
  page.net.block({ types: ["media", "font"] });
  connect(page, true);
  // Whose page this is goes with every word of it, so that the applet can hold it against its own person.
  publish = () => { const me = viewer(page.document); if (me) page.feed("upload").set({ ...upload, me: me.id }); };
  page.net.tap(["/graphql", "/api/v1/media/configure", "/rupload_ig", "/edit_media"], response => {
    try { dated(response.sentAt, () => read(response)); } catch (error) { console.warn("Instagram: an answer did not read", error); }
  }, { requestBody: true });
  page.net.tap(UPLOADS, response => {
    const id = uploaded(response);
    if (id) tell({ file: { id, at: Date.now() } });
  });
  let phase = "";
  const look = () => {
    // A failed upload gets no last answer, only these words in the composer.
    if (upload.stage === "sharing" && [...page.document.querySelectorAll('[role="dialog"]')].some(box => /couldn.t be shared/i.test(box.textContent ?? ""))) tell({ stage: "failed" });
    // How far the composer is, for a step whose own time ran out before the page got there.
    const at = shows(page.document, CROP) ? "crop" : shows(page.document, EDIT) ? "edit" : shows(page.document, CAPTION) ? "last" : shows(page.document, FILES) ? "open" : "";
    // Only some films get words written down by Instagram. Those have a part of their own in the composer.
    const speech = at === "last" && [...page.document.querySelectorAll(`${LAST} [role="button"], ${LAST} button`)].some(button => button.textContent?.trim() === "Accessibility");
    if (at !== upload.at || speech !== upload.speech) tell({ at, speech });
    const chat = /^\/direct\/t\/(\d+)\//.exec(page.location.pathname)?.[1] ?? "";
    const ready = chat && owns(page.document, chat) && page.document.querySelector('input[type="file"]') ? chat : "";
    if (ready !== upload.chat) tell({ chat: ready });
    point();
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
        meet(data);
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

/** What a chat needs before something can be sent in it: who and what is in it, and the stickers, GIFs and songs. */
function talk(data: Json, asked: Asked) {
  for (const [field, value] of Object.entries(data)) if (value && (field in directAnswers || /^xig_igd_stickers|^xfb_ig_audio/.test(field))) {
    try { handlers[field]?.(value, asked, data); } catch (error) { console.warn("Instagram: an answer did not read", field, error); }
  }
}

/** Everyone a handle belonged to in the answers this page has had. The page keeps its answers and may show an old one, so these are kept as long. */
const met = new Map<string, Set<string>>();
/** The composer looks people up by their handle and draws no more than that, so who a row stands for is known from the answers alone. */
function meet(data: Json) {
  for (const value of Object.values(data)) for (const one of list((value as Json | null)?.users)) {
    const person = (one?.user ?? one) as Json;
    const handle = text(person?.username, 60).toLowerCase(), id = text(person?.pk ?? person?.id, 40);
    if (!handle || !/^\d+$/.test(id)) continue;
    met.set(handle, (met.get(handle) ?? new Set()).add(id));
  }
  point();
}

function read(response: NetResponse) {
  const path = new URL(response.url, location.origin).pathname;
  const reply: Json | null = (() => { try { return JSON.parse(response.body.replace(/^for \(;;\);/, "")); } catch { return null; } })();
  if (path.startsWith("/rupload_ig")) {
    if (upload.stage === "sharing" && reply?.upload_id) tell({ sent: upload.sent + 1 });
    // A refused file says nothing about the post: Instagram sends the file again by itself, and may share after that.
    return;
  }
  if (path.startsWith("/api/v1/media/configure")) {
    // One that waits for its time is answered in a list, without a public address.
    const media = reply?.media ?? reply?.payload?.media ?? list(reply?.payload?.medias)[0]?.media_dict;
    if (media) return tell({ stage: "done", id: text(media.pk ?? media.id).split("_")[0], code: text(media.code) });
    // Instagram answers 202 while it still works on a film, and is then asked again.
    // Only a clear no is a failure: after an answer nobody here can read, the post may be there all the same.
    // Being told to come back later is no such answer either, since Instagram may ask again by itself.
    const code = number(reply?.payload?.statusCode);
    if ([response.status, code].some(status => status === 408 || status === 429)) return;
    if (refusal(response, reply) || refusal({ ...response, status: code }, reply?.payload ?? null)) tell({ stage: "failed", refused: true });
    return;
  }
  if (path.endsWith("/edit_media/")) {
    const refused = refusal(response, reply);
    if (refused) tell({ stage: "failed", refused: true });
    else if (response.status === 200 && reply?.status === "ok") tell({ stage: "done" });
    else return;
    return worded(!refused);
  }
  const { name, variables } = question(response.requestBody);
  settle(name, variables, response, reply);
  if (/Mutation$/.test(name)) return shelved(name, reply);
  const asked: Asked = { name, variables, url: new URL(response.url, location.origin), path: location.pathname };
  if (reply?.data) talk(reply.data, asked);
  else { const key = failedList(name, asked); if (key?.startsWith("tiles:")) reject(key, "failed"); }
  if (reply?.data) meet(reply.data);
  if (reply?.data) { shelves(reply.data, variables, location.pathname); plans(reply.data); }
  if (name !== "PolarisAPILocationSearchQuery") return;
  tell({
    query: text((variables.request as Json)?.search_query, 100),
    places: list((reply?.data as Json)?.ig_place_search?.meta_places).slice(0, 25).map(one => ({ id: text(one.id), name: text(one.name, 120), note: text(one.subtitle, 160) })).filter(one => one.id && one.name),
  });
}

const FILES = '[role="dialog"] input[type="file"]';
const CROP = '[role="dialog"][aria-label="Crop"]';
const EDIT = '[role="dialog"][aria-label="Edit"]';
/** The last part of a new post. A post that is edited has nearly the same one, and so has one that waits for its time, without a name. */
const EDITING = '[role="dialog"][aria-label="Edit info"]';
export const LAST = `[role="dialog"]:is([aria-label="Create new post"], [aria-label="Edit info"], :not([aria-label]):has(input[aria-label="Hours"]))`;
const CAPTION = `${LAST} [role="textbox"][contenteditable="true"]`;
/** The button with the day a post is planned for, such as "Wed, Jan 20, 2027". It opens a calendar. */
const day = (doc: Document) => [...doc.querySelectorAll<HTMLElement>(`${LAST} [role="button"]`)].find(button => /^\w{3}, \w{3} \d{1,2}, \d{4}$/.test(button.innerText.trim()));
const DAYS = '[role="grid"] [role="gridcell"]';
/** The list of people in a reel is open. */
const another = (doc: Document) => [...doc.querySelectorAll("button")].some(button => button.textContent?.trim() === "Add tag");
const PLACE = 'input[name="creation-location-input"]';
const MATES = 'input[name="creation-collaborator-input"]';
/** The people Instagram found, in a window without a name. */
const PEOPLE = '[role="dialog"]:not([aria-label]):has(input[type="checkbox"])';
/** The cross that takes the chosen place away. */
const UNPLACE = `${LAST} label:has(${PLACE}) [role="button"]:has(svg[aria-label="Close"])`;
export const SOON = { timeoutMs: 6_000 };

export const press = (css: string, more: object = {}): Step => ({ op: "click", target: { css }, ...SOON, ...more });
export const word = (within: string, text: string): Step => ({ op: "click", target: { css: `${within} [role="button"], ${within} button`, text, exact: true }, ...SOON });
/** Instagram looks for places and people only while the field is in use. */
const enter = (css: string, value: string): Step[] => [{ op: "focus", target: { css }, ...SOON }, { op: "fill", target: { css }, value, ...SOON }];
/** Some icons sit in a button inside another button, and only the inner one answers. */
const icon = (within: string, label: string) => `${within} button:has(svg[aria-label="${label}"]), ${within} [role="button"]:not(:has(button)):has(svg[aria-label="${label}"])`;

/**
 * Everything up to Share stays inside this page, so a step counts as done as soon as the page shows its result.
 * A step may be asked for again when its time ran out. When its result is there by then, it only has to say so.
 */
export const work = (args: Call, steps: Step[], done: () => boolean, again = done) => ({
  steps: again() ? [{ op: "scroll", target: { css: '[role="dialog"]' }, to: "intoView" } as Step] : steps,
  until: () => { if (!done()) return false; mark(args); return settled(args.submissionId); },
  deadlineMs: 14_000,
});

const shows = (doc: Document, css: string) => !!doc.querySelector(css);
const lines = (value: string) => value.replace(/\u00a0/g, " ").replace(/\n+/g, "\n").trim();
/** Instagram draws what it found in a box of its own, outside the composer. */
const found = () => [...document.querySelectorAll<HTMLElement>('[role="dialog"] button')];
const first = (element: Element) => (element as HTMLElement).innerText.split("\n")[0]!.trim();

/** A handle can pass to somebody else, so the reader's choice is a person and not a name. */
interface Person { handle: string; id: string }
/** One handle with two people behind it says nothing about the row on the page, so then it is nobody's. */
const isMet = ({ handle, id }: Person) => { const ids = met.get(handle.toLowerCase()); return !!id && ids?.size === 1 && ids.has(id); };
/** Where a person to name in a photo or reel is looked up. Instagram draws this outside the composer, with what it found right after the field. */
const NAMES = 'input[name="userSearchInput"]';
/** The only row that starts with this handle. While somebody is being named, only the rows nearest to that field count. */
const mate = (handle: string) => {
  let rows: HTMLElement[] = [];
  const field = document.querySelector(NAMES);
  if (!field) rows = found().filter(button => first(button) === handle);
  else for (let box = field.parentElement; box && !rows.length; box = box.parentElement) rows = [...box.querySelectorAll("button")].filter(button => first(button) === handle);
  return rows.length === 1 ? rows[0] : undefined;
};
const rowOf = (who: Person) => isMet(who) ? mate(who.handle) : undefined;
/** The person the reader chose, while the composer looks for them. */
let wanted: Person | null = null;
const WANTED = 'button[data-person="wanted"]';
/** Marks the row of the wanted person, and no other. Rows are drawn anew all the time. */
function point() {
  const row = wanted && rowOf(wanted);
  for (const old of document.querySelectorAll<HTMLElement>("button[data-person]")) if (old !== row) delete old.dataset.person;
  if (row) row.dataset.person = "wanted";
}
/** Presses the row of [who] once it is there. The page may give the marked row to somebody else, so it is looked at again right before. */
const choosing = <T extends { steps: Step[] }>(who: Person, plan: T) => {
  wanted = who;
  point();
  return { ...plan, guard: (element: Element | null, completed: number) => plan.steps[completed] !== choose || !!element && element === rowOf(who) };
};
const choose = press(WANTED);
const TAG = `${LAST} button[aria-label="Tag people"]`;
/** The photo that the composer shows, counted from 0, as the page itself has it. -1 when that is not certain. */
function shownPhoto(doc: Document): number {
  const box = doc.querySelector(LAST);
  if (!box?.querySelector(TAG)) return -1;
  // The first photo has no arrow back, and the last none onwards.
  if (!box.querySelector('svg[aria-label="Left chevron"]')) return 0;
  const dots = [...box.querySelectorAll("div")].find(row => row.children.length > 1 && [...row.children].every(dot => !dot.childNodes.length && dot.getBoundingClientRect().width > 0 && dot.getBoundingClientRect().width < 12));
  if (!dots) return -1;
  if (!box.querySelector('svg[aria-label="Right chevron"]')) return dots.children.length - 1;
  const looks = [...dots.children].map(dot => dot.className);
  const odd = looks.filter(look => looks.indexOf(look) === looks.lastIndexOf(look));
  return odd.length === 1 ? looks.indexOf(odd[0]!) : -1;
}
/** Whether the row of the person who is being named was pressed. */
let pressed = false;
/** Opens the field for a name with [open], unless it is open already, and looks a person up in it. As with those who are invited, the list has to stay the same for a moment. */
const naming = (doc: Document, args: Call & Person, open: Step[]) => {
  const still = steady(500);
  pressed = false;
  return work(args, [...(shows(doc, NAMES) ? enter(NAMES, "") : open), ...enter(NAMES, args.handle)], () => still(shows(doc, NAMES) ? rowOf(args)?.parentElement?.innerText ?? "" : ""));
};
/** True once the same words were seen for [ms] on end. No words never count. */
const steady = (ms: number) => {
  let last = "", since = 0;
  return (words: string) => {
    if (words !== last) { last = words; since = Date.now(); }
    return !!words && Date.now() - since >= ms;
  };
};

export const desk: Record<string, Command<any>> = {
  /** Opens Instagram's own composer. */
  deskOpen: ({ document }: CommandContext, args: Call) => {
    tell({ query: "", places: [], stage: "", speech: false, ai: false, sent: 0, refused: false, id: "", code: "" });
    return work(args, [press('a:has(svg[aria-label="New post"]), a:has(svg[aria-label="Post"])', { timeoutMs: 10_000 })], () => shows(document, FILES));
  },

  deskAttach: ({ document }: CommandContext, args: Call & { files: string[] }) =>
    work(args, [{ op: "attachFiles", target: { css: FILES }, files: args.files, ...SOON }], () => shows(document, CROP)),

  /** The files already have their final shape, so Instagram is told to leave it alone. */
  deskCrop: ({ document }: CommandContext, args: Call) => {
    const note = [...document.querySelectorAll('[role="dialog"] button')].some(button => button.textContent?.trim() === "OK");
    return work(args, [
      ...(note ? [word('[role="dialog"]', "OK")] : []),
      press(icon(CROP, "Select crop")), press(icon(CROP, "Photo outline icon")), word(CROP, "Next"),
    ], () => shows(document, EDIT));
  },

  /** A still of the applet's choice stands for the film. */
  deskCover: ({ document }: CommandContext, args: Call & { file: string }) => {
    let waited = 0;
    return work(args, [{ op: "attachFiles", target: { css: `${EDIT} form input[type="file"]` }, files: [args.file], ...SOON }], () => shows(document, EDIT) && ++waited > 4, () => false);
  },

  deskNext: ({ document }: CommandContext, args: Call) => work(args, [word(EDIT, "Next")], () => shows(document, CAPTION)),

  /** The editor keeps the words only once it is left, and what it then holds must be what was written. */
  deskCaption: ({ document }: CommandContext, args: Call & { text: string }) => work(args, [
    { op: "press", target: { css: CAPTION }, key: "a", modifiers: ["Control"], ...SOON },
    args.text ? { op: "type", target: { css: CAPTION }, text: args.text } : { op: "press", target: { css: CAPTION }, key: "Backspace" },
    { op: "blur", target: { css: CAPTION } },
  ], () => lines(document.querySelector<HTMLElement>(CAPTION)?.innerText ?? "") === lines(args.text)),

  deskPlaces: ({ document }: CommandContext, args: Call & { query: string }) => {
    const chosen = document.querySelector<HTMLInputElement>(PLACE)?.disabled;
    return work(args, [...(chosen ? [press(UNPLACE)] : []),
      ...enter(PLACE, args.query)], () => upload.query === args.query && (!upload.places.length || found().some(button => first(button) === upload.places[0]!.name)));
  },

  deskPlace: ({ document }: CommandContext, args: Call & { name: string; note: string }) => {
    const set = () => document.querySelector<HTMLInputElement>(PLACE)?.value === args.name && !!document.querySelector<HTMLInputElement>(PLACE)?.disabled;
    const row = found().find(button => first(button) === args.name && button.innerText.includes(args.note));
    if (row) row.dataset.place = "wanted";
    else if (!set()) throw new Error("The place is not in the list");
    return work(args, [press('[role="dialog"] button[data-place="wanted"]')], set);
  },

  deskUnplace: ({ document }: CommandContext, args: Call) => work(args, [press(UNPLACE)], () => document.querySelector<HTMLInputElement>(PLACE)?.disabled === false),

  /** Looks a person up. Instagram draws the list again when its answer comes, and that takes a tick away, so the list has to stay the same for a moment. */
  deskMate: (_: CommandContext, args: Call & Person) => {
    const still = steady(900);
    return work(args, enter(MATES, args.handle), () => still(rowOf(args) ? found().map(first).join("\n") : ""));
  },
  /** Asks the person who was looked up to share the post as its author, or takes that back. */
  deskInvite: (_: CommandContext, args: Call & Person & { on: boolean }) => {
    const still = steady(700);
    const right = () => rowOf(args)?.querySelector<HTMLInputElement>('input[type="checkbox"]')?.checked === args.on;
    return choosing(args, work(args, [choose], () => still(right() ? "right" : ""), right));
  },
  /** The window of a post that is edited has a Done of its own, which would save the post and close it. The field must not keep the focus, or the list opens again. */
  deskInvited: ({ document }: CommandContext, args: Call) => work(args, [word(PEOPLE, "Done"), { op: "blur", target: { css: MATES } }], () => shows(document, MATES) && !shows(document, PEOPLE)),

  /** Looks a person up for a point of the [photo] with that number. An earlier try may have moved on to a photo without hearing so, so the page is asked which one it shows. */
  deskTag: ({ document }: CommandContext, args: Call & { photo: number; x: number; y: number } & Person) => {
    const from = shownPhoto(document);
    if (from < 0) throw new Error("The page does not say which photo it shows");
    const turns = args.photo - from;
    const plan = naming(document, args, [
      ...Array.from({ length: Math.min(19, Math.abs(turns)) }, () => press(icon(LAST, `${turns > 0 ? "Right" : "Left"} chevron`))),
      { op: "click", target: { css: TAG }, gesture: "mouse", at: { x: args.x, y: args.y }, ...SOON },
    ]);
    return { ...plan, guard: (element: Element | null) => !element?.matches(`${TAG}, ${NAMES}`) || shownPhoto(document) === args.photo };
  },

  /** Looks a person up for a reel, where nobody has a point on the picture. After the [first], Instagram shows a list of them before it. */
  deskName: ({ document }: CommandContext, args: Call & Person & { first: boolean }) => naming(document, args, [
    // The button closes the list again when it is open, as it is after the first name.
    ...(another(document) ? [] : [press(`${LAST} button:has(svg[aria-label="Tags"])`)]),
    ...(args.first ? [] : [{ op: "click", target: { css: "button", text: "Add tag", exact: true }, ...SOON } as Step]),
  ]),

  /** Names the person who was looked up. The field goes away with that, and only a press of their row counts. */
  deskNamed: ({ document }: CommandContext, args: Call & Person) => {
    const plan = choosing(args, work(args, [choose], () => pressed && !shows(document, NAMES)));
    return { ...plan, guard: (element: Element | null, completed: number) => {
      const right = plan.guard(element, completed);
      if (right && plan.steps[completed] === choose) pressed = true;
      return right;
    } };
  },

  /** Chooses the day of [at], in seconds. The calendar opens at the month that is chosen now. */
  deskDay: ({ document }: CommandContext, args: Call & { at: number }) => {
    const wanted = new Date(args.at * 1000);
    const name = wanted.toLocaleDateString("en-US", { weekday: "short", month: "short", day: "numeric", year: "numeric" });
    const button = day(document);
    if (!button) throw new Error("There is no day to choose");
    const now = new Date(button.innerText);
    const months = (wanted.getFullYear() - now.getFullYear()) * 12 + wanted.getMonth() - now.getMonth();
    const open: Step = { op: "click", target: locate(button), ...SOON };
    return work(args, [
      // One left open may show any month, so it is closed first.
      ...(shows(document, DAYS) ? [open] : []), open,
      ...Array.from({ length: Math.min(2, Math.abs(months)) }, () => press(`button[aria-label="${months > 0 ? "Next" : "Previous"} month"]`)),
      { op: "click", target: { css: `${DAYS}:not([aria-disabled="true"])`, text: `${wanted.getDate()}`, exact: true }, ...SOON },
    ], () => day(document)?.innerText.trim() === name);
  },

  /** Types the time of [at] into the three small fields, which take one key after another. */
  deskClock: ({ document }: CommandContext, args: Call & { at: number }) => {
    const wanted = new Date(args.at * 1000);
    const hour = wanted.getHours();
    const css = (name: string) => `${LAST} input[role="spinbutton"][aria-label="${name}"]`;
    const pad = (value: number) => `${value}`.padStart(2, "0");
    const fields: [string, number, string][] = [["Hours", hour % 12 || 12, pad(hour % 12 || 12)], ["Minutes", wanted.getMinutes(), pad(wanted.getMinutes())], ["AM PM", hour < 12 ? 0 : 1, hour < 12 ? "a" : "p"]];
    const right = ([name, value]: [string, number, string]) => document.querySelector(css(name))?.getAttribute("aria-valuenow") === `${value}`;
    return work(args, fields.filter(field => !right(field)).flatMap(([name, , keys]): Step[] => [
      { op: "focus", target: { css: css(name) }, ...SOON }, ...[...keys].map((key): Step => ({ op: "press", target: { css: css(name) }, key })),
    ]), () => fields.every(right));
  },

  /** What the photos show, in their order, for people who cannot see them. Null leaves one as it is. */
  deskAlt: ({ document }: CommandContext, args: Call & { texts: (string | null)[] }) => {
    const css = `${LAST} input[name^="alt-text-"]`;
    return work(args, [
      ...(shows(document, css) ? [] : [word(LAST, "Accessibility")]),
      ...args.texts.flatMap((value, nth): Step[] => value !== null ? [{ op: "fill", target: { css, nth }, value, ...SOON }] : []),
    ], () => { const fields = document.querySelectorAll<HTMLInputElement>(css); return args.texts.every((value, nth) => value === null || fields[nth]?.value === value); });
  },

  /** Turns the switches with these names [on] or off, opening [part] first when they are not drawn yet. */
  deskSwitches: ({ document }: CommandContext, args: Call & { part: string; names: string[]; on: boolean }) => {
    const css = (name: string) => `${LAST} input[role="switch"][aria-label="${CSS.escape(name).replace(/\\ /g, " ")}"]`;
    const is = (name: string) => document.querySelector<HTMLInputElement>(css(name))?.checked;
    const left = args.names.filter(name => is(name) !== args.on);
    return work(args, [
      ...(args.part && args.names.some(name => !shows(document, css(name))) ? [word(LAST, args.part)] : []),
      ...left.map(name => press(css(name), { force: true })),
    ], () => args.names.every(name => is(name) === args.on));
  },

  /** Sends it, to be shared now or [later]. The press is recorded at once, because sending takes longer than any command may. */
  deskShare: (_: CommandContext, args: Call & { later: boolean }) => ({
    steps: [word(LAST, args.later ? "Schedule" : "Share")],
    guard: () => { tell({ stage: "sharing", sent: 0, refused: false }); mark(args); return true; },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  }),

  /** Opens a post of the reader's own for changes, on its own page. */
  postEdit: ({ document }: CommandContext, args: Call) => {
    tell({ query: "", places: [], stage: "", ai: false });
    const menu = [...document.querySelectorAll('[role="dialog"] button, [role="dialog"] [role="button"]')].some(row => row.textContent?.trim() === "Edit");
    return work(args, [
      ...(menu ? [] : [{ op: "click", target: { css: 'main [role="button"]:has(svg[aria-label="More options"])', nth: 0 }, timeoutMs: 10_000 } as Step]),
      word('[role="dialog"]', "Edit"),
    ], () => {
      if (!shows(document, EDITING) || !shows(document, CAPTION)) return false;
      tell({ ai: document.querySelector<HTMLInputElement>(`${EDITING} input[role="switch"][aria-label="Add AI label"]`)?.checked === true });
      return true;
    });
  },

  postDone: (_: CommandContext, args: Call) => ({
    steps: [word(EDITING, "Done")],
    guard: () => { tell({ stage: "sharing", refused: false }); mark(args); return true; },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  }),
};
