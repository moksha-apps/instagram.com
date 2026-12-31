/** Safe readings of what Instagram sent. Nothing here throws on a missing or odd value. */
export type Json = Record<string, any>;

/** Preserve long decimal IDs before JSON.parse rounds them. Only match object keys after an
 * opening brace or comma. Quotes inside JSON strings are escaped and cannot start a match. */
export function readJson(source: string): any {
  return JSON.parse(source.replace(/([,{]\s*"(?:pk|id|collection_id|media_id|comment_id|parent_comment_id|replied_to_comment_id|target_user_id|thread_key|thread_fbid|thread_id|ig_thread_igid|interop_messaging_user_fbid|sender_fbid|actor_fbid|participant_fbid|message_id|replied_to_message_id|reply_to_message_id|offline_threading_id)"\s*:\s*)([1-9]\d{15,})(?=\s*[,}])/g, '$1"$2"'));
}

/** Instagram converts the parent ID to a number and serializes it again. Its exact integer
 * and the shortest JSON representation must both preserve every digit. Never use the result as an ID. */
export function replyId(value: string) {
  if (!/^[1-9]\d{0,19}$/.test(value)) return false;
  const numeric = Number(value);
  return numeric.toFixed(0) === value && JSON.stringify(numeric) === value;
}

export const text = (value: unknown, max = 300) => (typeof value === "string" ? value.slice(0, max) : typeof value === "number" ? String(value) : "");
export const number = (value: unknown) => (typeof value === "number" && Number.isFinite(value) ? value : Number(value) || 0);
export const list = (value: unknown): Json[] => (Array.isArray(value) ? value.filter(item => item && typeof item === "object") : []);
export const id = (value: unknown) => { const found = text(value, 40); return /^\d{1,30}$/.test(found) ? found : ""; };

/** An address on Instagram's own media servers, or nothing. */
export function media(value: unknown): string {
  if (typeof value !== "string" || !value.startsWith("https://")) return "";
  try { return /(^|\.)(cdninstagram\.com|fbcdn\.net)$|^cdn\.fbsbx\.com$/.test(new URL(value).hostname) ? value : ""; } catch { return ""; }
}
export const https = (value: unknown, max = 600) => (typeof value === "string" && value.startsWith("https://") && value.length <= max ? value : "");

/** Where a link really leads. Instagram wraps some in an address of its own. */
export function outside(address: unknown): string {
  const plain = https(address, 3000);
  if (!plain) return "";
  try {
    const url = new URL(plain);
    return url.hostname === "l.instagram.com" && https(url.searchParams.get("u"), 1500) || https(plain, 1500);
  } catch { return ""; }
}

/** Leaves out what says nothing, so a row stays small. Kotlin reads an absent value as empty, zero or false. */
export function slim(value: Json): Json {
  return Object.fromEntries(Object.entries(value).filter(([, item]) =>
    item !== "" && item !== 0 && item !== false && item !== null && item !== undefined && !(Array.isArray(item) && item.length === 0)));
}
