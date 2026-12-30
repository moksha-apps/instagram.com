import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import test from "node:test";
import { commands } from "../../../site/commands.ts";
import { writeEvidence } from "../../../site/evidence.ts";
import { startNetwork } from "../../../site/network.ts";
import { connect } from "../../../site/store.ts";

const origin = "https://www.instagram.com";
const request = { target: "story 123", submissionId: "story", attemptId: "share" };

function observe(t) {
  globalThis.location = { origin, pathname: "/stories/reader/" };
  t.after(() => { delete globalThis.location; });
  const taps = [];
  const updates = [];
  const runtime = {
    net: {
      supported: true,
      tap(patterns, read, options) { taps.push({ patterns, read, options }); },
    },
    feed(name, key) { return { set(value) { updates.push({ name, key, value }); } }; },
  };
  connect(runtime);
  startNetwork(runtime);
  const photo = taps.find(tap => tap.patterns.includes("/rupload_igphoto/"));
  const api = taps.find(tap => tap.patterns.includes("/api/v1/"));
  return { photo, api, updates };
}

test("story sharing belongs to Instagram's app and has no page command", () => {
  const manifest = JSON.parse(readFileSync(new URL("../../../moksha.json", import.meta.url)));
  for (const name of ["storyAttach", "storyShare"]) {
    assert.equal(Object.hasOwn(manifest.commands, name), false);
    assert.equal(Object.hasOwn(commands, name), false);
  }
});

test("the photo observer never requests the bytes or confirms a story from upload replies", t => {
  const { photo, api, updates } = observe(t);
  assert.equal(photo.options?.requestBody, undefined);
  const response = { method: "POST", status: 200, sentAt: Date.now() };
  photo.read({ ...response, url: "https://rupload.instagram.com/rupload_igphoto/789",
    body: JSON.stringify({ status: "ok", upload_id: "789" }) });
  api.read({ ...response, url: origin + "/api/v1/web/create/configure_to_story/",
    requestBody: "upload_id=789", body: JSON.stringify({ status: "ok", media: { id: "34_123" } }) });
  assert.deepEqual(updates, []);
  assert.equal(writeEvidence(null, request).accepted, undefined);
});

test("only Instagram's story view request reaches the reader and it does not confirm a share", t => {
  const { api, updates } = observe(t);
  assert.equal(api.options?.requestBody, true);
  const response = {
    method: "POST", status: 200, sentAt: Date.now(), body: "{}",
    requestBody: new URLSearchParams({
      fb_api_req_friendly_name: "StoriesV2SeenMutation",
      variables: JSON.stringify({ reelMediaId: "34" }),
    }).toString(),
  };
  for (const url of ["https://example.org/api/graphql/", origin + "/other?next=/api/graphql/"]) {
    api.read({ ...response, url });
  }
  assert.deepEqual(updates, []);
  api.read({ ...response, url: origin + "/api/graphql/" });
  assert.equal(updates.length, 1);
  assert.equal(updates[0].name, "info");
  assert.equal(updates[0].key, "seen");
  assert.equal(updates[0].value.id, "34");
  assert.equal(writeEvidence(null, request).accepted, undefined);
});
