import type { NetResponse } from "@moksha/page";
import { tieNow } from "./bonds.ts";
import { BUTTONS, commentHeart, control, followButton, isHolder, storyHeart, type Button } from "./dom.ts";
import { replies } from "./store.ts";
import type { Json } from "./values.ts";

/** One write the person asked for, from just before the press until Instagram answers. */
export interface Attempt {
  target: string;
  submissionId: string;
  attemptId: string;
  /** The question that makes the change, by name, and whether its variables are the ones asked for. */
  question: RegExp;
  names: (variables: Json, response: NetResponse, reply: Json | null) => boolean;
  /** Whether the answer says that this very change was made. See `became` and `made`. */
  proof: (reply: Json) => boolean;
  /** For a press that makes several changes: told how each went, and says how all of them did once the last is known. */
  part?: (accepted: boolean) => boolean | undefined;
  startedAt: number;
}

/** Fields the host adds to every command. */
export interface Call { target: string; submissionId: string; attemptId: string }
export const pick = ({ target, submissionId, attemptId }: Call) => ({ target, submissionId, attemptId });

interface Entry { target: string; submissionId: string; attemptId: string; revision: string; accepted: boolean }

const ENTRIES_MAX = 60;
const entries = new Map<string, Entry>();
let active: Attempt | null = null;
let floor = 0;

export function begin(attempt: Omit<Attempt, "startedAt">) { active = { ...attempt, startedAt: Date.now() }; }

export const settled = (submissionId: string) => [...entries.values()].some(entry => entry.submissionId === submissionId);

/** Every value that an answer gives for [field], however deep. */
const given = (value: unknown, field: string): unknown[] => value === null || typeof value !== "object" ? []
  : Object.entries(value).flatMap(([name, part]) => name === field ? [part] : given(part, field));
/** For a change whose answer repeats what it is now: [field] has to be there and be [value]. */
export const became = (field: string, value: unknown) => (reply: Json) => { const all = given(reply.data, field); return all.length > 0 && all.every(one => one === value); };
const fills = (value: unknown): boolean => value !== null && value !== false && (typeof value !== "object" || Object.values(value).some(fills));
/** For a change with a part of its own in the answer: that [part] has to be there and to say that it is this very change, which [says] looks for. */
export const made = (part: RegExp, says: (value: any) => boolean) => ({ data }: Json) => {
  const all = Object.entries(data ?? {}).filter(([name]) => part.test(name));
  return all.length > 0 && all.every(([, value]) => says(value));
};
/** For a part that names whom or what was changed. A post is named as `<id>_<owner>`, and a repost has a number of its own beside that of the post. */
export const names = (id: string) => (value: any) => {
  const all: Json[] = Array.isArray(value) ? value : [value];
  return all.length > 0 && all.every(one => String(one?.media_id ?? one?.media?.id ?? one?.id ?? "").split("_")[0] === id);
};
/** For a part that holds nothing but the name Instagram gives to an answer that went well. */
export const typed = (name: string) => (value: any) => value?.__typename === name;
/** Whether an answer says anywhere that something went wrong, whatever else it holds. */
export const denies = (value: unknown): boolean => value !== null && typeof value === "object" && Object.entries(value).some(([name, part]) =>
  part === false && /^(success|ok|did_\w+)$/.test(name) || name === "status" && part === "fail" || name === "__typename" && /error|fail/i.test(String(part))
  || /^errors?$/.test(name) && (Array.isArray(part) ? part.length > 0 : !!part) || denies(part));
/** Whether an answer holds a result, so that a no beside it proves nothing. */
export const holdsAny = (reply: Json | null) => [reply?.data, reply?.media, reply?.did_delete, reply?.payload?.media, reply?.payload?.did_delete].some(part => part !== undefined && fills(part));

/** Records a move of the website that asks Instagram to change nothing, such as opening one of its panels. Without [there] it did not work, or not yet. */
export const mark = (call: Call, there = true) => record(pick(call), there);

/** For a move that is not needed any more. Moksha counts a command that did nothing as cancelled, so this one looks at the page once. */
export const already = (call: Call) => ({
  steps: [{ op: "scroll" as const, target: { css: "body" }, to: "intoView" as const }],
  until: () => { mark(call); return true; },
});

function record(call: Call, accepted: boolean) {
  floor = Math.max(Date.now(), floor + 1);
  entries.delete(call.target);
  entries.set(call.target, { ...call, revision: String(floor), accepted });
  if (entries.size > ENTRIES_MAX) entries.delete(entries.keys().next().value!);
}

const failed = (reply: Json | null) => Array.isArray(reply?.errors) && reply.errors.length > 0;
/** These say that an answer took too long, that the question met another one like it, that it came too soon after others, or that Instagram itself broke down. The change may have been made all the same. */
export const unclear = (status: number) => status >= 500 || [408, 409, 425, 429].includes(status);
/** Whether Instagram said no. An answer that is merely unfamiliar says nothing, since the change may well have been made. The same goes for one with both a result and an error. */
export const refusal = (response: NetResponse, reply: Json | null) =>
  !unclear(response.status) && !holdsAny(reply) && (response.status >= 400 && response.status < 500 || failed(reply) || reply?.status === "fail");

/** Records an answer only when it names the same thing and was sent after the press. Returns whether it proves that the change was made. */
export function settle(name: string, variables: Json, response: NetResponse, reply: Json | null): boolean {
  const attempt = active;
  if (!attempt || !attempt.question.test(name || response.url) || !attempt.names(variables, response, reply)) return false;
  if (response.sentAt !== undefined && response.sentAt < attempt.startedAt - 50) return false;
  const refused = refusal(response, reply);
  const proven = !refused && !failed(reply) && response.status === 200 && !!reply && !denies(reply) && attempt.proof(reply);
  if (!proven && !refused) return false;
  let accepted = proven;
  if (attempt.part) {
    const all = attempt.part(accepted);
    if (all === undefined) return proven;
    accepted = all;
  }
  active = null;
  record(pick(attempt), accepted);
  return proven;
}

/** The host's independent read of a write: a baseline first, then this submission's own result. */
export function writeEvidence(_: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Json;
  if (typeof target !== "string") return null;
  const entry = entries.get(target);
  if (entry && entry.submissionId === submissionId && entry.attemptId === attemptId) return { ...entry };
  return { target, revision: entry?.revision ?? "0" };
}

/** The same for asking a list for more, which changes nothing on Instagram. The target is `more <list>`. */
export function viewEvidence(_: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Json;
  if (typeof target !== "string") return null;
  const revision = replies(target.slice(target.indexOf(" ") + 1));
  return { target, submissionId, attemptId, revision: String(revision), accepted: revision > 0 };
}

/**
 * What one button says now, for a target like `like <code>`, `story <slide id>`, `comment <id>` or `follow <handle>`. The revision is 0 when it is not on the
 * page, 1 when the button is off and 2 when it is on. Kotlin asks before a write, so a post that is already as wanted
 * never becomes a write.
 */
export function buttonEvidence(doc: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Json;
  if (typeof target !== "string") return null;
  // Which document this is. The one before a reload can still answer for a moment.
  if (target === "document") return { target, submissionId, attemptId, revision: String(Math.round(performance.timeOrigin)), accepted: true };
  const [button = "", name = ""] = target.split(" ");
  // What is set for a person, as `tie:<kind>:<id> <handle>`, and whether they are followed, as `follow:<id> <handle>`.
  const [tie, kind = "", id = ""] = button.split(":");
  const follow = tie === "follow";
  if (tie === "tie") {
    const on = /^[\w.]{1,40}$/.test(name) ? tieNow(doc, kind, id, name) : null;
    return { target, submissionId, attemptId, revision: on === null ? "0" : on ? "2" : "1", accepted: on !== null };
  }
  if (!follow && button !== "story" && button !== "comment" && !Object.hasOwn(BUTTONS, button) || !/^[\w.-]{1,40}$/.test(name)) return null;
  const found = follow ? isHolder(name, kind) ? followButton(doc, name) : null : button === "story" ? storyHeart(doc, name) : button === "comment" ? commentHeart(doc, name) : control(doc, name, button as Button);
  const revision = found ? (found.on ? 2 : 1) : 0;
  return { target, submissionId, attemptId, revision: String(revision), accepted: revision > 0 };
}
