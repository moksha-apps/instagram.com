import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { changed } from "../../../site/changes.ts";
import { commands } from "../../../site/commands.ts";
import { writeEvidence } from "../../../site/evidence.ts";
import { connect } from "../../../site/store.ts";

const manifest = JSON.parse(readFileSync(new URL("../../../moksha.json", import.meta.url)));
const request = { target: "desk", submissionId: "copy", attemptId: "review" };

test("reviewing a collection cannot submit its selection through the page bridge", () => {
  assert.equal(Object.hasOwn(commands, "shelfDone"), false);
  assert.equal(Object.hasOwn(manifest.commands, "shelfDone"), false);
  assert.equal(writeEvidence(null, request).accepted, undefined);
});

test("individual website bookmarks update the named posts without completing a collection copy", () => {
  const updates = [];
  connect({ feed(name, key) {
    assert.equal(name, "info");
    assert.equal(key, "changes");
    return { set({ all }) { updates.push(all); } };
  } });
  for (const id of ["11", "12"]) {
    changed("SavePostMutation", { media_id: id }, { data: { media_save: { media_id: id + "_123" } } });
    assert.equal(writeEvidence(null, request).accepted, undefined);
  }
  assert.equal(updates.length, 2);
  assert.deepEqual(Object.values(updates.at(-1)).map(({ id, kind, on }) => [id, kind, on]),
    [["11", "save", true], ["12", "save", true]]);
});

test("a mismatched, refused or incomplete bookmark cannot change the displayed selection", () => {
  const updates = [];
  connect({ feed() { return { set(value) { updates.push(value); } }; } });
  for (const reply of [
    { data: { media_save: { id: "31_123" } } },
    { data: { media_save: [{ id: "13" }, { id: "14" }] } },
    { data: { media_save: { id: "13" } }, errors: [{}] },
    { data: { media_save: { id: "13", success: false } } },
    { data: {} }, null,
  ]) changed("SavePostMutation", { media_id: "13" }, reply);
  changed("PolarisAPIEditCollectionMutation", { collection_id: "7", media_id: "13" }, { data: { success: true } });
  assert.deepEqual(updates, []);
  assert.equal(writeEvidence(null, request).accepted, undefined);
});
