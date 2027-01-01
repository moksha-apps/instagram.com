import assert from "node:assert/strict";
import test from "node:test";
import { chatRecipients, directAnswers, startDirect } from "../../../site/direct.ts";
import { connect } from "../../../site/store.ts";

const headers = new Map();
const rows = new Map();
const runtime = {
  document: { readyState: "loading" },
  net: { tapSocket() {} },
  feed(name, key) {
    return {
      set(value) { if (name === "info") headers.set(key, value); },
      publish(items) { if (name === "live") rows.set(key, items); },
    };
  },
};
connect(runtime);
startDirect(runtime);

test("a new chat needs a unique person, handle and messaging address", () => {
  const one = { pk: "7", username: "first", interop_messaging_user_fbid: "12345678901234567890" };
  const two = { pk: "8", username: "second", interop_messaging_user_fbid: "9" };
  const found = chatRecipients([one, two]);
  assert.deepEqual(found.map(row => row.key), ["7", "8"]);
  assert.equal(found[0].data.fbid, one.interop_messaging_user_fbid);
  for (const other of [{ ...two, pk: one.pk }, { ...two, username: "FIRST" },
      { ...two, interop_messaging_user_fbid: one.interop_messaging_user_fbid }]) {
    assert.deepEqual(chatRecipients([one, other]), []);
  }
  assert.deepEqual(chatRecipients([{ ...one, interop_messaging_user_fbid: Number(one.interop_messaging_user_fbid) },
    { ...two, is_meta_ai_bot: true }, { ...one, username: "not a handle" }, { ...one, interop_messaging_user_fbid: "" }]), []);
});

test("identical chat contacts keep their first position and cannot hide an identity conflict", () => {
  const one = { pk: "7", username: "first", interop_messaging_user_fbid: "12345678901234567890" };
  const two = { pk: "8", username: "second", interop_messaging_user_fbid: "9" };
  const copy = { ...one, full_name: "Another display name" };
  assert.deepEqual(chatRecipients([one, two, copy, { ...two }, one]), chatRecipients([one, two]));
  for (const conflict of [
    { ...one, pk: "10" }, { ...one, username: "renamed" }, { ...one, username: "FIRST" },
    { ...one, interop_messaging_user_fbid: "11" },
  ]) {
    for (const users of [[one, copy, conflict, two], [conflict, two, one, copy], [copy, conflict, one, conflict, two]]) {
      assert.deepEqual(chatRecipients(users), chatRecipients([two]));
    }
  }
});

test("a note cannot open a chat for a different author", () => {
  const note = author_id => ({ inbox_tray_item_id: "99", note_dict: { author_id, text: "Hello" },
    pog_info: { pog_users: [{ pk: "12", username: "synthetic" }] } });
  directAnswers.response({ inbox_tray_items: [note("13")] });
  assert.equal(rows.get("notes").length, 0);
  directAnswers.response({ inbox_tray_items: [note("12")] });
  assert.equal(rows.get("notes")[0].value.data.who.id, "12");
});

const edges = (...items) => ({ edges: items.map(node => ({ node })) });
const thread = key => ({
  thread_key: key,
  thread_fbid: "9" + key,
  users: [{ pk: "12", username: "synthetic" }],
  viewer: { interop_messaging_user_fbid: "20" },
  slide_messages: edges({
    message_id: "100", sender_fbid: "30", timestamp_ms: 100,
    text_body: "A lilac tree", content: { __typename: "SlideMessageText" },
  }),
});

function link(chat) {
  directAnswers.get_slide_thread_nullable({ as_ig_direct_thread: chat }, { variables: { thread_fbid: chat.thread_fbid } });
}

function mailbox(chat, folder) {
  const wrapped = { id: chat.thread_key, as_ig_direct_thread: chat };
  const value = { threads_by_folder: folder === "hidden" ? edges() : edges(wrapped) };
  const whole = folder === "inbox" ? {} : { spamMailbox: { threads_by_folder: folder === "hidden" ? edges(wrapped) : edges() } };
  directAnswers.get_slide_mailbox_for_iris_subscription(value, { variables: {}, path: "/" }, whole);
}

test("a link's default placement is not evidence of an accepted chat", () => {
  const chat = thread("101");
  link(chat);
  assert.equal(headers.get("chat:9101").key, "101");
  assert.equal(headers.get("chat:101").folder, undefined);
  assert.equal(rows.get("inbox")[0].value.data.folder, undefined);
  assert.equal(rows.get("inbox")[0].value.data.unread, true);
  assert.equal(rows.get("inbox")[0].value.data.lastId, "100");
  mailbox(chat, "asks");
  assert.equal(headers.get("chat:101").folder, "asks");
  assert.equal(rows.get("asks")[0].value.data.folder, "asks");
  assert.equal(rows.get("asks")[0].value.data.unread, true);
  assert.equal(rows.get("inbox").length, 0);
  link(chat);
  assert.equal(headers.get("chat:101").folder, "asks");
});

test("mailbox evidence follows the resolved key in either delivery order", () => {
  const hidden = thread("102");
  mailbox(hidden, "hidden");
  link(hidden);
  assert.equal(headers.get("chat:102").folder, "hidden");
  const accepted = thread("103");
  link(accepted);
  mailbox(accepted, "inbox");
  assert.equal(headers.get("chat:103").folder, "inbox");
  assert.equal(rows.get("inbox").find(row => row.key === "103").value.data.folder, "inbox");
});

test("missing sender and viewer IDs never exempt a message as our own", () => {
  const chat = thread("104");
  delete chat.viewer;
  delete chat.slide_messages.edges[0].node.sender_fbid;
  link(chat);
  assert.notEqual(rows.get("chat:104")[0].value.data.mine, true);
  assert.notEqual(rows.get("inbox").find(row => row.key === "104").value.data.mine, true);
});
