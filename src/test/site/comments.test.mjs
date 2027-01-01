import assert from "node:assert/strict";
import test from "node:test";
import { commentReceipt } from "../../../site/comments.ts";
import { settle, viewEvidence } from "../../../site/evidence.ts";
import { readReplies } from "../../../site/replies.ts";
import { connect } from "../../../site/store.ts";
import { readJson } from "../../../site/values.ts";

function reader(desk = false) {
  const items = [];
  connect({ feed(feed, key) {
    return {
      publish(rows) { items.push({ feed, key, rows }); },
      set(data) { items.push({ feed, key, data }); },
    };
  } }, desk);
  return items;
}

test("desktop replies stay with their exact parent and advance only that list", () => {
  const parent = "90071992547409931";
  const output = reader(true);
  const variables = readJson(`{"parent_comment_id":${parent}}`);
  const connection = (pk, id = parent) => ({ child_comments_connection: {
    edges: [{ node: { pk, parent_comment_id: id, user: { pk: "2", username: "author" } } }],
    page_info: { has_next_page: pk === "99" }
  } });
  const revision = key => viewEvidence({}, { target: `more ${key}:${parent}` }).revision;
  readReplies(connection("99"), { variables: {} }, true);
  readReplies(connection("99"), { variables: { parent_comment_id: Number(parent) } }, true);
  readReplies(connection("99", "1"), { variables }, true);
  readReplies(connection("99"), { variables, denied: true }, true);
  readReplies(connection("99"), { variables, denied: true }, false);
  const rounded = Number(parent);
  readReplies(connection("99", rounded), { variables: { parent_comment_id: String(rounded) } }, true);
  assert.deepEqual(output, []);
  readReplies(connection("99"), { variables }, true);
  readReplies(connection("100"), { variables: { ...variables, after: "next" } }, true);
  assert.equal(revision("deskThread"), "2");
  assert.equal(revision("thread"), "0");
  assert.equal(output[0].feed, "deskBatch");
  assert.equal(output[0].rows[0].key, "99");
  assert.equal(output[1].feed, "deskTimeline");
  assert.equal(output[1].key, `deskThread:${parent}`);
  assert.equal(output[1].data.more, true);
  assert.equal(output[3].data.more, false);
  assert.equal(output[3].data.batches, 2);
  assert.equal(output[1].data.run, output[3].data.run);
});

const write = { token: "draft", owner: "5", post: "42", code: "ABC_1", text: "Try 42",
  target: "comment ABC_1", submissionId: "submission", attemptId: "attempt" };
const answer = (input, changes = {}, sentAt = Date.now()) => settle("PolarisPostCommentInputRevampedMutation",
  { input }, { sentAt, status: 200 }, { data: { xig_comment_create: { comment: {
    pk: "90071992547409931", text: write.text, user: { pk: write.owner }, ...changes
  } } } });

test("a comment needs this post, writer, exact returned ID and a new response", () => {
  const output = reader();
  const input = { text: write.text, media_id: "42_5" };
  commentReceipt(write);
  assert.equal(answer({ ...input, media_id: "43" }), false);
  assert.equal(answer({ ...input, media_id: "43", other: "42" }), false);
  assert.equal(answer({ text: write.text, unrelated: "42" }), false);
  assert.equal(answer({ text: write.text, unrelated: "42" }, { media_id: "43" }), false);
  assert.equal(answer({ text: "42" }, { text: "42" }), false);
  assert.equal(answer(input, {}, 10), false);
  assert.equal(answer(input, { user: { pk: "6" } }), false);
  assert.equal(answer(input, { media_id: "43" }), false);
  assert.equal(answer(input, { pk: Number("90071992547409931") }), false);
  assert.equal(answer(input, { parent_comment_id: "1" }), false);
  assert.deepEqual(output, []);
  assert.equal(answer(input), true);
  assert.equal(answer(input), false);
  assert.equal(output.length, 1);
  assert.equal(output[0].data.id, "90071992547409931");
  assert.equal(output[0].data.parent, "");
});

test("a number in the comment cannot replace a missing media target", () => {
  const output = reader();
  commentReceipt({ ...write, text: "42", token: "digits" });
  assert.equal(answer({ text: "42" }, { text: "42" }), false);
  assert.equal(answer({ media_id: "42" }, { text: "42" }), false);
  assert.equal(answer({ media_id: "42", text: "42" }, { text: "42" }), true);
  assert.equal(output.length, 1);
});

test("only a top-level comment can use a literal empty parent field", () => {
  const input = { text: write.text, media_id: write.post };
  const empty = { parent_comment_id: "" };
  const cases = [[empty, {}], [{}, empty], [empty, empty], [empty, { replied_to_comment_id: "" }]];
  for (const [index, [request, response]] of cases.entries()) {
    const output = reader();
    const token = `top-level-${index}`;
    commentReceipt({ ...write, token, submissionId: token });
    assert.equal(answer({ ...input, ...request }, response), true);
    assert.equal(answer({ ...input, ...request }, response), false);
    assert.equal(output.length, 1);
    assert.equal(output[0].data.token, token);
    assert.equal(output[0].data.parent, "");
  }
});

test("an empty parent cannot mask invalid or conflicting IDs or a mismatched post", () => {
  const output = reader();
  const input = { text: write.text, media_id: write.post, parent_comment_id: "" };
  commentReceipt(write);
  for (const value of ["19", " ", "invalid", 0, false, {}, [], Number("90071992547409931")]) {
    assert.equal(answer({ ...input, parent_comment_id: value }), false);
    assert.equal(answer({ ...input, nested: { replied_to_comment_id: value } }), false);
    assert.equal(answer(input, { parent_comment_id: value }), false);
    assert.equal(answer(input, { parent_comment_id: "", replied_to_comment_id: value }), false);
    assert.equal(answer(input, { parent_comment_id: "", parentCommentId: value }), false);
  }
  assert.equal(answer(input, { media_id: "43" }), false);
  assert.equal(answer({ ...input, media_id: "43" }), false);
  assert.equal(answer(input, { user: { pk: "6" } }), false);
  assert.equal(answer(input, { text: "another draft" }), false);
  assert.deepEqual(output, []);
});

test("an unnamed post number needs a matching media field on the returned comment", () => {
  const output = reader();
  commentReceipt(write);
  assert.equal(answer({ text: write.text, other: "42" }, { media_id: "42_5" }), true);
  assert.equal(output.length, 1);
});

test("an unsafe numeric parent cannot stand in for the rounded digits of a reply target", () => {
  const output = reader();
  const rounded = Number("90071992547409931");
  const id = String(rounded);
  const input = { text: write.text, media_id: write.post, parent_comment_id: id };
  commentReceipt({ ...write, token: "rounded", to: { id, thread: "" } });
  assert.equal(answer({ ...input, parent_comment_id: rounded }, { parent_comment_id: id }), false);
  assert.equal(answer(input, { parent_comment_id: rounded }), false);
  assert.deepEqual(output, []);
});

test("a reply cannot be confirmed under another parent or by digits in the draft", () => {
  const output = reader();
  const input = { text: write.text, media_id: write.post, parent_comment_id: "19" };
  commentReceipt({ ...write, to: { id: "26", thread: "19" } });
  assert.equal(answer({ ...input, parent_comment_id: "", unrelated: "19" }, { parent_comment_id: "19" }), false);
  assert.equal(answer({ ...input, replied_to_comment_id: "" }, { parent_comment_id: "19" }), false);
  assert.equal(answer(input, { parent_comment_id: "" }), false);
  assert.equal(answer(input, { parent_comment_id: "19", replied_to_comment_id: "" }), false);
  assert.equal(answer(input, { parent_comment_id: "19", parentCommentId: "20" }), false);
  assert.equal(answer({ ...input, parent_comment_id: "26" }), false);
  assert.equal(answer({ ...input, parent_comment_id: undefined, unrelated: "19" }), false);
  assert.equal(answer(input, { parent_comment_id: "20" }), false);
  assert.equal(answer(input, { parent_comment_id: "19", replied_to_comment_id: "20" }), false);
  assert.deepEqual(output, []);
  assert.equal(answer(input), true);
  assert.equal(output[0].data.parent, "19");
});
