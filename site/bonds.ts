import { given } from "./evidence.ts";
import { id, type Json } from "./values.ts";

export const followTarget = (value: unknown) =>
  typeof value === "number" && !Number.isSafeInteger(value) ? "" : id(value);

/** The receipt and the relationship shown on screen must agree, even for a nested private request. */
export function followState(reply: Json) {
  function flag(key: string) {
    const values = given(reply.data, key);
    if (!values.length) return undefined;
    const first = values[0];
    return typeof first === "boolean" && values.every(one => one === first) ? first : null;
  }
  const following = flag("following");
  const requested = flag("outgoing_request");
  if (following === null || requested === null || following && requested) return null;
  if (requested) return "requested";
  return following === true ? "following" : following === false ? "unfollowed" : null;
}

export const followed = (on: boolean) => (reply: Json) => {
  const state = followState(reply);
  return on ? state === "following" || state === "requested" : state === "unfollowed";
};
