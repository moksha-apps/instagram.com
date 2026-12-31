import type { Json } from "./values.ts";

/** A limit on this viewer still lets them read the conversation. */
export function commentAccess(source: Json) {
  return { noComments: source.comments_disabled === true, viewerLimited: source.commenting_disabled_for_viewer === true };
}

const visible = (node: Element) => node.getClientRects().length > 0 && !node.closest('[hidden],[aria-hidden="true"],[data-polaris-long-press="true"]');
const restriction = /^(?:only (?:followers|people (?:who follow (?:this account|[\w.]+)|(?:this account|[\w.]+) follows)|people mentioned in this post) can comment(?: on this post)?|comments (?:on this post )?(?:have been limited|are limited|are turned off)|commenting (?:has been limited|is turned off)(?: on this post)?)[.!]?$/i;

/** Read the post's composer, never comment bodies, typed text or unrelated GIF pickers. */
export function commentTools(doc: Document) {
  const code = /^\/p\/([\w-]{5,40})\/comments\/?$/.exec(doc.location.pathname)?.[1];
  if (!code) return null;
  const fields = [...doc.querySelectorAll<HTMLTextAreaElement>("form textarea")].filter(visible);
  const box = fields.length === 1 ? fields[0] : undefined;
  const disabled = !!box && (box.disabled || box.readOnly || box.getAttribute("aria-disabled") === "true");
  const labels = disabled ? [box?.placeholder, box?.getAttribute("aria-label")] : [];
  if (!box || disabled) {
    for (const node of [...doc.querySelectorAll('main [role="status"],main [role="alert"],form [role="note"]')].slice(0, 8)) {
      if (visible(node) && !node.childElementCount) labels.push(node.textContent);
    }
  }
  const notice = labels.map(label => label?.trim()).find(label => label && label.length <= 160 && restriction.test(label)) ?? "";
  const form = box?.closest("form");
  const gif = !!form && !disabled && [...form.querySelectorAll('button,[role="button"]')].slice(0, 12).some(button => {
    if (!visible(button) || button.closest('[disabled],[aria-disabled="true"]')) return false;
    const label = button.getAttribute("aria-label") || button.querySelector("svg[aria-label]")?.getAttribute("aria-label") || button.textContent;
    return /^(?:(?:add|choose|select|search)(?: a)? )?gifs?$/i.test(label?.trim() ?? "");
  });
  return { code, notice, disabled, gif };
}
