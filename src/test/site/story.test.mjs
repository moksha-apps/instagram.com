import assert from "node:assert/strict";
import test from "node:test";
import { compose } from "../../../site/compose.ts";
import { settle, writeEvidence } from "../../../site/evidence.ts";
import { startNetwork } from "../../../site/network.ts";
import { connect } from "../../../site/store.ts";

const origin = "https://www.instagram.com";
const url = origin + "/api/v1/web/create/configure_to_story/";
const published = { status: "ok", media: { id: "34_123", user: { pk: "123" } } };

function story(key) {
  const args = { owner: "123", ask: key, ai: true, target: "story 123", submissionId: "send-" + key, attemptId: "press-" + key };
  const document = { location: { origin, pathname: "/create/story/" } };
  const command = compose.storyShare({ document }, args);
  const results = [];
  connect({
    feed(name, key) {
      assert.equal(name, "info");
      assert.equal(key, "story sent");
      return { set(value) { results.push(value); } };
    },
  });
  return {
    args, document, results,
    press: () => command.guard({ textContent: "Add to your story" }, 1),
    label: () => command.guard({ textContent: "Add AI label" }, 0),
    done: () => command.until(document),
    accepted: () => writeEvidence(document, args).accepted,
  };
}

function answer(body, overrides = {}) {
  return settle("", {}, { method: "POST", url, requestBody: "upload_id=789", sentAt: Date.now(), status: 200, ...overrides }, body);
}

function upload(overrides = {}) {
  const url = origin + "/rupload_igphoto/789";
  assert.equal(answer({ status: "ok", upload_id: "789" }, { url, requestBody: undefined, ...overrides }), false);
}

test("only the final press in the matching story composer starts an attempt", () => {
  const draft = story("composer");
  draft.document.location.pathname = "/create/post/";
  assert.equal(draft.press(), false);
  draft.document.location.pathname = "/create/story/";
  draft.args.target = "story 456";
  assert.equal(draft.press(), false);
  draft.args.target = "story 123";
  assert.equal(draft.label(), true);
  assert.equal(answer(published), false);
  assert.equal(draft.press(), true);
  assert.equal(draft.done(), false);
  assert.equal(draft.accepted(), undefined);
  assert.deepEqual(draft.results, []);
});

test("incomplete, ambiguous and unrelated replies leave the story unconfirmed", () => {
  const draft = story("interrupted");
  assert.equal(draft.press(), true);
  upload();
  for (const response of [
    { sentAt: 0 }, { sentAt: undefined }, { method: "GET" },
    { url: origin + "/api/v1/feed/?next=/create/configure_to_story/" },
    { url: origin + "/api/v1/create/configure/" },
  ]) assert.equal(answer(published, response), false);
  for (const status of [202, 408, 409, 425, 429, 503]) {
    assert.equal(answer({ status: "fail" }, { status }), false);
    assert.equal(answer({ status: "fail", payload: { statusCode: status } }), false);
  }
  for (const body of [
    null, { status: "ok" }, { status: "fail", media: published.media },
    { payload: { statusCode: 202, media: published.media } },
    { media: { id: "34_456" } }, { media: { id: "34_123", user_id: "456" } },
    { media: { id: "34_123_456" } }, { media: {} },
  ]) assert.equal(answer(body), false);
  assert.equal(draft.done(), false);
  assert.equal(draft.accepted(), undefined);
  assert.deepEqual(draft.results, []);
});

test("a late reply to an interrupted press cannot complete the next attempt", t => {
  t.mock.timers.enable({ apis: ["Date"], now: 1000 });
  const old = story("first");
  assert.equal(old.press(), true);
  upload();
  const sentAt = Date.now();
  t.mock.timers.tick(10);
  const next = story("second");
  assert.equal(next.press(), true);
  upload();
  assert.equal(answer(published, { sentAt }), false);
  assert.equal(next.done(), false);
  assert.equal(answer({ payload: { statusCode: 200, media: published.media } },
    { url: origin + "/api/v1/media/configure_to_story/?source=web" }), true);
  assert.equal(answer(published), false);
  assert.equal(old.accepted(), undefined);
  assert.equal(next.accepted(), true);
  assert.equal(next.done(), true);
  assert.deepEqual(next.results, [{ ask: "second", ok: true }]);
});

test("a clear refusal finishes only the requested submission", () => {
  const draft = story("rejected");
  assert.equal(draft.press(), true);
  upload();
  assert.equal(answer({ status: "fail" }, { status: 400 }), false);
  assert.equal(draft.done(), true);
  assert.equal(draft.accepted(), false);
  assert.deepEqual(draft.results, [{ ask: "rejected", ok: false }]);
});

test("configuration must name the photo uploaded after this press", () => {
  const draft = story("matched");
  assert.equal(draft.press(), true);
  upload({ sentAt: 0 });
  assert.equal(answer(published), false);
  upload({ status: 500 });
  assert.equal(answer(published), false);
  upload();
  assert.equal(answer(published, { requestBody: undefined }), false);
  assert.equal(answer(published, { requestBody: "upload_id=456" }), false);
  assert.equal(answer({ ...published, upload_id: "456" }), false);
  assert.equal(answer({ status: "fail" }, { status: 400, requestBody: "upload_id=456" }), false);
  assert.equal(draft.accepted(), undefined);
  assert.equal(answer({ ...published, upload_id: "789" }, { requestBody: undefined }), true);
  assert.equal(draft.accepted(), true);
  assert.deepEqual(draft.results, [{ ask: "matched", ok: true }]);
});

test("two distinct uploads after the same press leave the target ambiguous", () => {
  const draft = story("ambiguous");
  assert.equal(draft.press(), true);
  upload();
  answer({ status: "ok", upload_id: "456" }, { url: origin + "/rupload_igphoto/456" });
  assert.equal(answer(published), false);
  assert.equal(answer(published, { requestBody: "upload_id=456" }), false);
  assert.equal(draft.accepted(), undefined);
  assert.deepEqual(draft.results, []);
});

test("network observers ignore lookalike origins and never request photo bytes", t => {
  const draft = story("network");
  globalThis.location = draft.document.location;
  t.after(() => { delete globalThis.location; });
  const taps = [];
  startNetwork({ net: {
    supported: true,
    tap(patterns, read, options) { taps.push({ patterns, read, options }); },
  } });
  const photo = taps.find(tap => tap.patterns.includes("/rupload_igphoto/"));
  const publish = taps.find(tap => tap.patterns.includes("/api/v1/"));
  assert.equal(photo.options?.requestBody, undefined);
  assert.equal(publish.options?.requestBody, true);
  assert.equal(draft.press(), true);
  const fields = { method: "POST", status: 200, sentAt: Date.now() };
  const file = { ...fields, body: JSON.stringify({ status: "ok", upload_id: "789" }) };
  const config = { ...fields, url, body: JSON.stringify(published), requestBody: "upload_id=789" };
  photo.read({ ...file, url: "https://example.org/rupload_igphoto/789" });
  publish.read(config);
  assert.equal(draft.accepted(), undefined);
  photo.read({ ...file, url: "https://rupload.instagram.com/rupload_igphoto/789" });
  publish.read({ ...config, url: url.replace(origin, "https://example.org") });
  assert.equal(draft.accepted(), undefined);
  publish.read(config);
  assert.equal(draft.accepted(), true);
  assert.deepEqual(draft.results, [{ ask: "network", ok: true }]);
});
