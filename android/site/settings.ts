import type { Command, CommandContext, Step } from "@moksha/page";
import { pictures } from "./compose.ts";
import { locate } from "./dom.ts";
import { begin, became, mark, pick, settled, type Call } from "./evidence.ts";
import { info } from "./store.ts";
import type { Json } from "./values.ts";

/** Which question saves a setting, whether it asks for the wanted value, and whether the answer says that Instagram has it. */
interface Saved { question: RegExp; asks: (variables: Json, wanted: boolean | string, body: URLSearchParams) => boolean; has: (reply: Json, variables: Json) => boolean }
/** A switch, found by its label. Some pages have two of the same name, one below the other. */
interface Switch extends Saved { label: string; nth?: number; confirm?: { on: string; off: string } }
/** One of several answers to a question. Instagram puts the question and the answer into the id. */
interface Choice extends Saved { ask: string; values: string[]; confirm?: string }
type Control = Switch | Choice;

/** Most settings are one named value, which a switch shows as it is stored. The answer repeats the value that Instagram kept. */
const stored = (id: string): Saved => ({
  question: /Settings2Update\w+StorageMutation$/,
  asks: ({ storage_id, value }, wanted) => storage_id === id && value === wanted,
  has: ({ data }, { value }) => [data?.xdt_api__v1__settings__set_bool, data?.xdt_api__v1__settings__set_string].some(kept => kept?.value === value && !kept.error_name_value),
});
const PEOPLE = ["everyone", "people_you_follow", "off"];

/** Every page of settings the applet draws itself, by its address, with the controls it holds. */
const PAGES: Record<string, Record<string, Control>> = {
  "/accounts/settings/v2/account_privacy": { private: { label: "Private profile", confirm: { on: "Switch to private", off: "Switch to public" }, ...stored("account_privacy_setting") } },
  "/accounts/activity_status": { active: { label: "", question: /ActivityStatus\w*Mutation$/, asks: ({ disabled }, wanted) => disabled === (wanted ? 0 : 1), has: ({ data }) => data?.xig_set_presence_disabled?.status === true } },
  "/accounts/settings/v2/tags_and_mentions": {
    tag: { ask: "Who can tag you", values: PEOPLE, ...stored("tags_mentions_who_can_tag") },
    mention: { ask: "Who can @mention you", values: PEOPLE, ...stored("tags_mentions_who_can_mention") },
  },
  "/accounts/manually_approve_tags": { approve: { label: "Tag options", question: /\/usertags\/review_preference\//, asks: (_, wanted, body) => body.get("enabled") === (wanted ? "1" : "0"), has: reply => reply.status === "ok" } },
  "/accounts/settings/v2/sharing_and_reuse": {
    stories: { label: "Story shares", ...stored("allow_story_sharing_in_messages") },
    posts: { label: "Posts and reels to stories", ...stored("allow_post_and_reel_sharing_to_stories") },
    reposts: { label: "Reposts on posts and reels", ...stored("allow_reposts_on_posts_and_reels") },
    embeds: { ask: "Website embeds", values: ["1", "2"], ...stored("allow_website_embeds") },
    products: { label: "Allow your reels and posts to be featured with products", ...stored("allow_requests_to_feature_your_posts_in_shops") },
    approveProducts: { label: "Automatically approve featured content requests", ...stored("featured_content_approval_mode") },
  },
  "/accounts/settings/v2/hidden_words": {
    comments: { label: "Hide comments", nth: 0, ...stored("hidden_words_hide_comments") },
    advanced: { label: "Advanced comment filtering", ...stored("hidden_words_advanced_comment_filtering") },
    requests: { label: "Hide message requests", nth: 0, ...stored("hidden_words_hide_message_requests") },
    ownComments: { label: "Hide comments", nth: 1, ...stored("custom_words_hide_comments") },
    ownRequests: { label: "Hide message requests", nth: 1, ...stored("custom_words_hide_message_requests") },
  },
  "/accounts/settings/v2/sensitive_content": { sensitive: { ask: "Choose how much sensitive content to see:", values: ["2", "1", "0"], confirm: "Confirm", ...stored("sensitive_content_control_v2") } },
  "/accounts/settings/v2/hidden_feedback": { counts: { label: "Hide like and share counts", ...stored("hidden_feedback_counts_enabled") } },
  "/accounts/settings/v2/archiving_and_downloading": { archive: { label: "Save story to archive", ...stored("archiving_save_story_to_archive") } },
  "/accounts/settings/v2/message_controls": {
    write: { ask: "Who can send you message requests", values: ["everyone", "people_i_may_know", "nobody"], ...stored("message_reachability_one_on_one_message") },
    group: { ask: "Who can add you to group chats", values: ["everyone", "people_i_follow"], ...stored("message_reachability_group_message") },
  },
  "/accounts/accessibility": { motion: { label: "Reduce motion", question: /AccessibilitySection\w*Mutation$/, asks: ({ input }, wanted) => input?.is_enabled === wanted, has: ({ data }, { input }) => data?.set_is_reduce_motion_setting_enabled_user?.user?.is_reduce_motion_setting_enabled === input.is_enabled } },
};

const EDIT = "/accounts/edit";
const EDITS = { ai: "AI-generated profile", suggest: "Show account suggestions on profiles" };
const GENDER = 'main [role="button"][aria-haspopup="menu"]';
const GENDERS = ["Female", "Male", "Custom", "Prefer not to say"];
const TEXT = 'input[type="text"][aria-label="Gender"], input[type="text"][placeholder="Gender"]';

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
  return switches(doc, control.label)[control.nth ?? 0]?.checked;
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

interface Setting extends Call { key: string; value: boolean | string }

interface Edit extends Call { bio?: string; ai?: boolean; suggest?: boolean; gender?: string; custom?: string }

const CHANGE: Step = { op: "click", target: { css: 'main [role="button"]', text: "Change photo", exact: true }, timeoutMs: 6_000 };
const PHOTO = /ProfilePic\w*Mutation$|\/web_change_profile_picture\//;

export const settings: Record<string, Command<any>> = {
  /** Turns one switch or picks one answer. Instagram saves it at once. */
  setting: ({ document }: CommandContext, args: Setting) => {
    const page = here(document);
    const control = Object.hasOwn(PAGES, page) && Object.hasOwn(PAGES[page]!, args.key) ? PAGES[page]![args.key]! : null;
    const found = !control ? null : "ask" in control ? control.values.includes(String(args.value)) ? answer(document, control.ask, String(args.value)) : null
      : switches(document, control.label)[control.nth ?? 0];
    if (!control || !found) throw new Error("The setting is not on the page");
    const target = locate(found);
    if (now(document, control) === args.value) return {
      steps: [{ op: "scroll", target, to: "intoView" }],
      guard: () => { mark(args); return true; },
      until: () => settled(args.submissionId),
    };
    const confirm = "ask" in control ? control.confirm : control.confirm?.[args.value ? "on" : "off"];
    return {
      steps: [
        { op: "click", target } as Step,
        ...(confirm ? [{ op: "click", target: { css: '[role="dialog"] button', text: confirm, exact: true }, timeoutMs: 5_000 } as Step] : []),
      ],
      guard: (element: Element | null, completed: number) => {
        if (here(document) !== page) return false;
        if (completed === 0 && (element !== found || now(document, control) === args.value)) return false;
        let sent: Json = {};
        begin({ ...pick(args), question: control.question, names: (variables, response) => control.asks(sent = variables, args.value, new URLSearchParams(response.requestBody ?? "")), proof: reply => control.has(reply, sent) });
        return true;
      },
      until: () => {
        if (!settled(args.submissionId)) return false;
        readSettings(document);
        return true;
      },
      deadlineMs: 14_000,
    };
  },

  /** Fills in what changed and sends the form once. */
  profileSave: ({ document }: CommandContext, args: Edit) => {
    if (here(document) !== EDIT) throw new Error("The form is not on the page");
    const steps: Step[] = [];
    if (args.bio !== undefined) steps.push({ op: "fill", target: { css: "main textarea" }, value: args.bio });
    for (const key of ["ai", "suggest"] as const) {
      const one = switches(document, EDITS[key])[0];
      if (args[key] === undefined || one?.checked === args[key]) continue;
      if (!one) throw new Error("The switch is not on the page");
      steps.push({ op: "click", target: locate(one) });
    }
    if (args.gender !== undefined) {
      if (!GENDERS.includes(args.gender)) throw new Error("Unknown gender");
      const menu = document.querySelector(GENDER);
      if (menu?.getAttribute("aria-expanded") !== "true") steps.push({ op: "click", target: { css: GENDER } });
      steps.push({ op: "click", target: { css: `input[type="checkbox"][aria-label="${args.gender}"]` }, timeoutMs: 4_000 });
      // The other answers close the menu themselves.
      if (args.gender === "Custom") steps.push({ op: "fill", target: { css: TEXT }, value: args.custom ?? "", timeoutMs: 4_000 }, { op: "click", target: { css: GENDER }, force: true });
    }
    steps.push({ op: "click", target: { css: 'main [role="button"]', text: "Submit", exact: true }, timeoutMs: 3_000 });
    return {
      steps,
      guard: (element: Element | null) => {
        if (here(document) !== EDIT) return false;
        if (said(element) === "Submit") begin({ ...pick(args), question: /\/web\/accounts\/edit\/$|\/web\/accounts\/edit\/\?/, names: () => true, proof: reply => reply.status === "ok" });
        return true;
      },
      until: () => settled(args.submissionId),
      deadlineMs: 14_000,
    };
  },

  /** Instagram moves on to its own cropping page, which ends the command too. The applet then looks where the page is. */
  profilePhoto: ({ document }: CommandContext, args: Call & { files: string[] }) => {
    pictures();
    return {
      steps: [{ op: "attachFiles", target: { css: 'main input[type="file"][accept*="jpeg"]', nth: 0 }, files: args.files, timeoutMs: 6_000 }],
      guard: () => here(document) === EDIT,
      until: () => { if (!document.location.pathname.startsWith("/create/")) return false; mark(args); return settled(args.submissionId); },
      deadlineMs: 14_000,
    };
  },

  /** Takes the picture as it is, since the applet has already cropped it. */
  profilePhotoSave: ({ document }: CommandContext, args: Call) => ({
    steps: [{ op: "click", target: { css: 'button, [role="button"]', text: "Save", exact: true }, timeoutMs: 10_000 }],
    guard: () => {
      if (!document.location.pathname.startsWith("/create/")) return false;
      begin({ ...pick(args), question: PHOTO, names: () => true, proof: became("has_profile_pic", true) });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  }),

  profilePhotoGone: ({ document }: CommandContext, args: Call) => ({
    steps: [CHANGE, { op: "click", target: { css: '[role="dialog"] button', text: "Remove Current Photo", exact: true }, timeoutMs: 5_000 }],
    guard: (element: Element | null) => {
      if (here(document) !== EDIT) return false;
      if (element?.closest('[role="dialog"]')) begin({ ...pick(args), question: PHOTO, names: () => true, proof: became("has_profile_pic", false) });
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  }),
};
