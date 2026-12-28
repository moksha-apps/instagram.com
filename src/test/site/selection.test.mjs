import assert from "node:assert/strict";
import test from "node:test";
import { commands } from "../../../site/commands.ts";
import { settle, writeEvidence } from "../../../site/evidence.ts";

function fixture(key) {
  const dialog = {};
  const button = { closest: () => dialog };
  const tile = (name, checked = true) => ({
    closest: () => dialog,
    querySelector: selector => selector.startsWith("svg") ? checked : { style: { backgroundImage: 'url("https://example.test/' + name + '?x=1")' } },
  });
  const rows = [tile("one.jpg"), tile("two.jpg"), tile("other.jpg", false)];
  const document = { location: { pathname: "/reader/saved/x/7/" }, querySelectorAll: () => rows };
  const args = { collection: "7", posts: ["11", "12"], files: ["one.jpg", "two.jpg"], target: "desk", submissionId: key, attemptId: "attempt-" + key };
  return { document, rows, tile, args, button, plan: commands.shelfDone({ document }, args) };
}

test("Done requires exactly the requested pictures and destination", () => {
  for (const change of [
    f => f.rows.splice(1, 1),
    f => f.rows.push(f.tile("extra.jpg")),
    f => f.rows.push(f.tile("one.jpg", false)),
    f => f.rows.push(f.tile("two.jpg")),
    f => f.document.location.pathname = "/reader/saved/other/8/",
    f => f.args.files[1] = "one.jpg",
    f => f.args.posts[1] = "11",
    f => f.rows[0].closest = () => ({}),
  ]) {
    const f = fixture("guard");
    change(f);
    assert.equal(f.plan.guard(f.button, 0), false);
  }
});

const answer = (post, dest = "7", sentAt = Date.now(), request = "7") =>
  settle("PolarisAPIEditCollectionMutation", { collection_id: request, media_id: post }, { sentAt, status: 200 },
    { data: { xig_media_collection_add_media: { collection: { id: dest } } } });

test("a copy needs separate matching receipts and ignores old, duplicate and unrelated replies", () => {
  const f = fixture("receipts");
  assert.equal(f.plan.guard(f.button, 0), true);
  for (const reply of [() => answer("11", "8"), () => answer("11", "7", 1), () => answer("110"),
    () => answer("11", "7", Date.now(), "8"), () => answer("12"), () => answer("12")]) {
    reply();
    assert.equal(f.plan.until(), false);
  }
  answer("11_123");
  assert.equal(f.plan.until(), true);
  assert.equal(writeEvidence(null, f.args).accepted, true);
});

test("a partial result and a refusal never complete a multi-post copy", () => {
  const f = fixture("partial");
  assert.equal(f.plan.guard(f.button, 0), true);
  answer("11");
  settle("PolarisAPIEditCollectionMutation", { collection_id: "7", media_id: "12" }, { status: 400 }, { errors: [{}] });
  assert.equal(f.plan.until(), false);
});
