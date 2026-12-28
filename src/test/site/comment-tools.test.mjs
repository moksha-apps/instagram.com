import assert from "node:assert/strict";
import test from "node:test";
import { commentAccess, commentTools } from "../../../site/comment-tools.ts";

function page({ disabled = false, notice = "", label = "GIF", hidden = false, unavailable = false } = {}) {
  const visible = { getClientRects: () => [1], closest: () => null };
  const button = { ...visible, getAttribute: () => label, closest: selector => selector.includes("disabled") ? unavailable : hidden };
  const box = { ...visible, disabled, getAttribute: () => null, placeholder: notice, value: "Only followers can comment.",
    closest: selector => selector === "form" ? { querySelectorAll: () => [button] } : null };
  return { location: { pathname: "/p/ABC_1/comments/" }, querySelectorAll: selector => selector === "form textarea" ? [box] : [] };
}

test("a viewer restriction leaves the conversation readable", () => {
  assert.deepEqual(commentAccess({ commenting_disabled_for_viewer: true }), { noComments: false, viewerLimited: true });
  assert.deepEqual(commentAccess({ comments_disabled: true }), { noComments: true, viewerLimited: false });
  assert.deepEqual(commentAccess({}), { noComments: false, viewerLimited: false });
});

test("only a bounded audience notice reaches the applet", () => {
  const notice = "Only people this account follows can comment on this post.";
  assert.deepEqual(commentTools(page({ disabled: true, notice })), { code: "ABC_1", notice, disabled: true, gif: false });
  assert.equal(commentTools(page({ disabled: true, notice: "Something unrelated" })).notice, "");
  assert.equal(commentTools(page({ notice })).notice, "");
  const doc = page();
  doc.querySelectorAll = selector => selector === "form textarea" ? [] : [{ textContent: notice, getClientRects: () => [1], closest: () => true }];
  assert.equal(commentTools(doc).notice, "");
  doc.querySelectorAll = selector => selector === "form textarea" ? [] : [{ textContent: notice, getClientRects: () => [1], closest: () => null }];
  assert.equal(commentTools(doc).notice, notice);
});

test("GIF entry follows the visible enabled comment control and clears on navigation", () => {
  const doc = page({ label: "Add a GIF" });
  assert.equal(commentTools(doc).gif, true);
  for (const options of [{ disabled: true }, { hidden: true }, { unavailable: true }, { label: "Post" }]) {
    assert.equal(commentTools(page(options)).gif, false);
  }
  doc.location.pathname = "/direct/inbox/";
  assert.equal(commentTools(doc), null);
});
