import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { changed } from "../../../site/changes.ts";
import { collectionReceipt } from "../../../site/collection.ts";
import { commands } from "../../../site/commands.ts";
import { settle } from "../../../site/evidence.ts";
import { connect } from "../../../site/store.ts";

const manifest = JSON.parse(readFileSync(new URL("../../../moksha.json", import.meta.url)));

test("a new grid requires this creation's post selection, returned name and exact collection ID", () => {
  const results = [];
  connect({ feed(feed, key) {
    assert.equal(feed, "deskTimeline");
    assert.equal(key, "createdCollection");
    return { set(value) { results.push(value); } };
  } }, true);
  const edit = { mode: "new", folder: "", name: "Birds", posts: ["11", "12"],
    target: "collection new 1", submissionId: "1", attemptId: "2", tag: "new-1" };
  const answer = (ids, name, id) => settle("PolarisAPICreateCollectionMutation",
    { name: "Birds", ids }, { sentAt: Date.now(), status: 200 },
    { data: { xig_media_collection_create: { collection: { collection_name: name, collection_id: id } } } });
  const id = "90071992547409931";
  collectionReceipt(edit);
  assert.equal(answer(["11"], "Birds", id), false);
  assert.equal(answer(["11", "11"], "Birds", id), false);
  assert.equal(answer(["11", "12", "13"], "Birds", id), false);
  assert.equal(answer(edit.posts, "Other", id), false);
  assert.equal(answer(edit.posts, "Birds", ""), false);
  assert.equal(answer(edit.posts, "Birds", Number(id)), false);
  assert.deepEqual(results, []);
  assert.equal(answer(edit.posts, "Birds", id), true);
  assert.equal(answer(edit.posts, "Birds", "14"), false);
  assert.deepEqual(results, [{ tag: "new-1", id }]);
});

test("a numeric collection name cannot stand in for its selected post", () => {
  const results = [];
  connect({ feed() { return { set(value) { results.push(value); } }; } }, true);
  const edit = { mode: "new", folder: "", name: "11", posts: ["11"], target: "collection new 2",
    submissionId: "2", attemptId: "3", tag: "new-2" };
  collectionReceipt(edit);
  const answer = media_ids => settle("PolarisAPICreateCollectionMutation", { input: { collection_name: "11", media_ids } },
    { sentAt: Date.now(), status: 200 },
    { data: { xig_media_collection_create: { collection: { collection_name: "11", collection_id: "90" } } } });
  assert.equal(answer([]), false);
  assert.equal(answer(["12"]), false);
  assert.equal(answer(["11_5", "12_5"]), false);
  assert.deepEqual(results, []);
  assert.equal(answer(["11_5"]), true);
  assert.deepEqual(results, [{ tag: "new-2", id: "90" }]);
});

test("an empty collection accepts only an empty selection", () => {
  const results = [];
  connect({ feed() { return { set(value) { results.push(value); } }; } }, true);
  collectionReceipt({ mode: "new", folder: "", name: "Travel", posts: [], target: "collection new 3",
    submissionId: "3", attemptId: "4", tag: "new-3" });
  const answer = ids => settle("PolarisAPICreateCollectionMutation", { name: "Travel", ids },
    { sentAt: Date.now(), status: 200 },
    { data: { xig_media_collection_create: { collection: { name: "Travel", id: "91" } } } });
  assert.equal(answer(["11"]), false);
  assert.deepEqual(results, []);
  assert.equal(answer([]), true);
  assert.deepEqual(results, [{ tag: "new-3", id: "91" }]);
});

test("reviewing a collection cannot submit its selection through the page bridge", () => {
  assert.equal(Object.hasOwn(commands, "shelfDone"), false);
  assert.equal(Object.hasOwn(manifest.commands, "shelfDone"), false);
});

test("individual website bookmarks update only the named posts", () => {
  const updates = [];
  connect({ feed(name, key) {
    assert.equal(name, "info");
    assert.equal(key, "changes");
    return { set({ all }) { updates.push(all); } };
  } });
  for (const id of ["11", "12"]) {
    changed("SavePostMutation", { media_id: id }, { data: { media_save: { media_id: id + "_123" } } });
  }
  assert.equal(updates.length, 2);
  assert.deepEqual(Object.values(updates.at(-1)).map(({ id, kind, on }) => [id, kind, on]),
    [["11", "save", true], ["12", "save", true]]);
});

test("a mismatched, refused or incomplete bookmark emits no change", () => {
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
});
