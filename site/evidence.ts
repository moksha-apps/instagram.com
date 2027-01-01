import type { NetResponse } from "@moksha/page";
import { commentRow, discussing, follow, postControl, relationship } from "./dom.ts";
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
export const given = (value: unknown, field: string): unknown[] => value === null || typeof value !== "object" ? []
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
  if (response.sentAt === undefined || response.sentAt < attempt.startedAt) return false;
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
export function viewEvidence(doc: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Json;
  if (typeof target !== "string") return null;
  const row = /^row ([\w-]{5,40}) (\d{1,30})$/.exec(target);
  if (row) {
    const found = doc.location.pathname === `/p/${row[1]}/` && !!commentRow(doc, row[2]!);
    return { target, submissionId, attemptId, revision: found ? "1" : "0", accepted: found };
  }
  const revision = replies(target.slice(target.indexOf(" ") + 1));
  return { target, submissionId, attemptId, revision: String(revision), accepted: revision > 0 };
}

/**
 * What the page shows now. `document` tells which document this is, since the one before a reload can still answer for a moment.
 * A heart or bookmark reads 0 when unknown, 1 when off and 2 when on. Discussion and profile checks return 1 when ready.
 */
export function pageEvidence(doc: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Json;
  if (typeof target !== "string") return null;
  const said = (revision: number) => ({ target, submissionId, attemptId, revision: String(revision), accepted: revision > 0 });
  if (target === "document") return said(Math.round(performance.timeOrigin));
  const chat = /^message (\d{1,40})$/.exec(target);
  if (chat) return said(doc.location.pathname.startsWith("/direct/t/") &&
    doc.querySelectorAll('[role="textbox"][data-lexical-editor="true"]').length === 1 ? 1 : 0);
  const profile = /^(?:profile|following) ([\w.]{1,30}) (\d{1,30})$/.exec(target);
  if (profile) return said(follow(doc, profile[1]!, profile[2]!, target.startsWith("profile ")) ? 1 : 0);
  const check = /^relationship ([\w.]{1,30}) (\d{1,30})$/.exec(target);
  if (check) {
    const found = relationship(doc, check[1]!, check[2]!);
    return said(!found || found.button.closest('[aria-hidden="true"]') ? 0 : found.following ? 2 : 1);
  }
  const post = /^discussion ([\w-]{1,40}) (\d{1,30})$/.exec(target);
  if (post) return said(discussing(doc, post[1]!, post[2]!) && doc.querySelector("form textarea") ? 1 : 0);
  const [, kind, code] = /^(like|save|repost) ([\w-]{1,40})$/.exec(target) ?? [];
  if (!code || !kind) return null;
  const found = postControl(doc, code, kind);
  return said(found ? found.on ? 2 : 1 : 0);
}
