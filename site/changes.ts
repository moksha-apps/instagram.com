import { followed } from "./bonds.ts";
import { became, denies, made, names } from "./evidence.ts";
import { askedAt } from "./media.ts";
import { info } from "./store.ts";
import { type Json } from "./values.ts";

type Kind = { kind: string; question: RegExp; on: boolean; proof: (id: string) => (reply: Json) => boolean };

/** What the person can change on Instagram's own page and the applet shows too. Each question names the post by its number. */
const KINDS: Kind[] = [
  { kind: "like", question: /MediaLikeMutation$/, on: true, proof: () => became("has_liked", true) },
  { kind: "like", question: /MediaUnlikeMutation$/, on: false, proof: () => became("has_liked", false) },
  { kind: "save", question: /SaveMutation$|SavePostMutation$/, on: true, proof: id => made(/media_save$/, names(id)) },
  { kind: "save", question: /UnsaveMutation$|UnsavePostMutation$/, on: false, proof: id => made(/media_unsave$/, names(id)) },
  { kind: "repost", question: /CreateMediaRepostMutation$/, on: true, proof: id => made(/create_media_note/, names(id)) },
  { kind: "repost", question: /DeleteMediaRepost\w*Mutation$/, on: false, proof: id => made(/delete_repost$/, names(id)) },
  { kind: "follow", question: /[^n]FollowMutation$/, on: true, proof: () => followed(true) },
  { kind: "follow", question: /UnfollowMutation$/, on: false, proof: () => followed(false) },
];
export function change(kind: string, on: boolean) {
  return KINDS.find(entry => entry.kind === kind && entry.on === on)!;
}

const CHANGES_MAX = 40;
let changes: Json = {};

/** Whether the change that is [held] outlasts one asked for [at] a time. The later one counts, and of two at once the one that claims less. */
const stands = (held: Json, at: number) => held.at <= Date.now() && (held.at > at || held.at === at && (!held.on || held.asked === true));

/**
 * Publishes a change once Instagram has confirmed it for the very post or person its question named. Confirmations come in any order, so
 * each is dated by when it was asked for, and one that comes late takes nothing back.
 */
export function changed(name: string, variables: Json, reply: Json | null) {
  if (!reply?.data || reply.errors || denies(reply)) return;
  for (const { kind, question, on, proof } of KINDS) {
    if (!question.test(name)) continue;
    const given = kind === "follow" ? variables.target_user_id : variables.input?.media_id ?? variables.media_id;
    const id = String(given ?? "").split("_")[0]!;
    if (!/^\d{1,30}$/.test(id) || !proof(id)(reply)) continue;
    const key = `${kind}:${id}`;
    const at = askedAt();
    if (changes[key] && stands(changes[key], at)) continue;
    const { [key]: _, ...others } = changes;
    const status = Object.values(reply.data).map((part: any) => part?.friendship_status).find(Boolean);
    changes = Object.fromEntries([...Object.entries(others), [key, { kind, id, on, ...(status && { asked: status.outgoing_request === true && status.following !== true }), at }]].slice(-CHANGES_MAX));
    info("changes", { all: changes });
  }
}
