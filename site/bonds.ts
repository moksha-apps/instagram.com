import { became } from "./evidence.ts";
import type { Json } from "./values.ts";

/** A private account gets a request first, which counts as following here. */
export const followed = (on: boolean) => (reply: Json) => became("following", on)(reply) || on && became("outgoing_request", true)(reply);
