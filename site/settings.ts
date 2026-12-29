import { info } from "./store.ts";
import type { Json } from "./values.ts";

/** A switch, found by its label. Some pages have two of the same name, one below the other. */
interface Switch { label: string; nth?: number }
/** One of several answers to a question. Instagram puts the question and the answer into the id. */
interface Choice { ask: string; values: string[] }
type Control = Switch | Choice;

const PEOPLE = ["everyone", "people_you_follow", "off"];

/** Every page of settings the applet draws itself, by its address, with the controls it holds. */
const PAGES: Record<string, Record<string, Control>> = {
  "/accounts/settings/v2/account_privacy": { private: { label: "Private profile" } },
  "/accounts/activity_status": { active: { label: "" } },
  "/accounts/settings/v2/tags_and_mentions": {
    tag: { ask: "Who can tag you", values: PEOPLE },
    mention: { ask: "Who can @mention you", values: PEOPLE },
  },
  "/accounts/manually_approve_tags": { approve: { label: "Tag options" } },
  "/accounts/settings/v2/sharing_and_reuse": {
    stories: { label: "Story shares" },
    posts: { label: "Posts and reels to stories" },
    reposts: { label: "Reposts on posts and reels" },
    embeds: { ask: "Website embeds", values: ["1", "2"] },
    products: { label: "Allow your reels and posts to be featured with products" },
    approveProducts: { label: "Automatically approve featured content requests" },
  },
  "/accounts/settings/v2/hidden_words": {
    comments: { label: "Hide comments", nth: 0 },
    advanced: { label: "Advanced comment filtering" },
    requests: { label: "Hide message requests", nth: 0 },
    ownComments: { label: "Hide comments", nth: 1 },
    ownRequests: { label: "Hide message requests", nth: 1 },
  },
  "/accounts/settings/v2/sensitive_content": { sensitive: { ask: "Choose how much sensitive content to see:", values: ["2", "1", "0"] } },
  "/accounts/settings/v2/hidden_feedback": { counts: { label: "Hide like and share counts" } },
  "/accounts/settings/v2/archiving_and_downloading": { archive: { label: "Save story to archive" } },
  "/accounts/settings/v2/message_controls": {
    write: { ask: "Who can send you message requests", values: ["everyone", "people_i_may_know", "nobody"] },
    group: { ask: "Who can add you to group chats", values: ["everyone", "people_i_follow"] },
  },
  "/accounts/accessibility": { motion: { label: "Reduce motion" } },
};

const EDIT = "/accounts/edit";
const EDITS = { ai: "AI-generated profile", suggest: "Show account suggestions on profiles" };
const GENDER = 'main [role="button"][aria-haspopup="menu"]';

const here = (doc: Document) => doc.location.pathname.replace(/\/$/, "");
/** The words of a control, without the names of its icons. */
const said = (element: Element | null | undefined) => {
  const copy = element?.cloneNode(true) as Element | undefined;
  for (const icon of copy?.querySelectorAll("svg") ?? []) icon.remove();
  return copy?.textContent?.trim() ?? "";
};
const switches = (doc: Document, label: string) => [...doc.querySelectorAll<HTMLInputElement>('input[role="switch"]')].filter(one => !label || one.getAttribute("aria-label") === label);
const answer = (doc: Document, ask: string, value: string) => doc.getElementById(`IGDSRadioButton${ask}${value}`) as HTMLInputElement | null;
const submit = (doc: Document) => [...doc.querySelectorAll('main [role="button"]')].find(one => said(one) === "Submit") ?? null;

/** What a control says now. Undefined when the page does not show it. */
function now(doc: Document, control: Control): boolean | string | undefined {
  if ("ask" in control) return control.values.find(value => answer(doc, control.ask, value)?.checked);
  // A page with more or fewer of them than expected has changed, and then nothing says which is meant.
  const found = switches(doc, control.label);
  return found.length === (control.nth === undefined ? 1 : 2) ? found[control.nth ?? 0]!.checked : undefined;
}

/** Tells what the settings on the current page are, straight from its controls. */
export function readSettings(doc: Document) {
  const page = here(doc);
  if (page === EDIT) {
    const bio = doc.querySelector<HTMLTextAreaElement>("main textarea");
    const gender = doc.querySelector(GENDER);
    // While something is changed but not sent, the form does not say what Instagram has.
    if (!bio || !gender || submit(doc)?.getAttribute("aria-disabled") !== "true") return;
    info("form:edit", { bio: bio.value, gender: said(gender), ai: switches(doc, EDITS.ai)[0]?.checked, suggest: switches(doc, EDITS.suggest)[0]?.checked });
    return;
  }
  const controls = Object.hasOwn(PAGES, page) ? PAGES[page]! : null;
  if (!controls) return;
  const found: Json = {};
  for (const [key, control] of Object.entries(controls)) {
    const value = now(doc, control);
    if (value !== undefined) found[key] = value;
  }
  if (Object.keys(found).length) info(`form:${page.slice(page.lastIndexOf("/") + 1)}`, found);
}
