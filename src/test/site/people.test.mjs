import assert from "node:assert/strict";
import test from "node:test";
import { followed } from "../../../site/bonds.ts";
import { changed } from "../../../site/changes.ts";
import { connect } from "../../../site/store.ts";
import { identified, follow } from "../../../site/dom.ts";
import { pageEvidence } from "../../../site/evidence.ts";

function profile(labels, { path = "/reader/", title = "reader", disabled = false, hidden = false } = {}) {
  const buttons = labels.map(innerText => ({ innerText, contains: () => false,
    closest: s => disabled || hidden && s === '[aria-hidden="true"]' ? {} : null }));
  const header = { querySelectorAll: s => s === "h1,h2" ? [{ textContent: title }] : buttons };
  return { location: { pathname: path }, querySelectorAll: s => s === "main header" ? [header] : [] };
}

const read = doc => pageEvidence(doc, { target: "relationship reader 7" }).revision;

test("a private request cannot become Following in either the receipt or the displayed relationship", () => {
  const updates = [];
  connect({ feed() { return { set({ all }) { updates.push(all); } }; } });
  const reply = status => ({ data: { result: { user: { friendship_status: status } } } });
  const request = reply({ following: false, outgoing_request: true });
  const follow = reply({ following: true, outgoing_request: false });
  const send = (target_user_id, result) => changed("UserFollowMutation", { target_user_id }, result);
  assert.equal(followed(true)(request), true);
  assert.equal(followed(false)(request), false);
  assert.equal(followed(false)(reply({ following: false, outgoing_request: false })), true);
  for (const conflict of [reply({ following: true, outgoing_request: true }),
      reply({ following: true, outgoing_request: "false" }),
      { data: { first: { following: true }, other: { following: false } } }]) {
    assert.equal(followed(true)(conflict), false);
    assert.equal(followed(false)(conflict), false);
    send("7", conflict);
  }
  send("7_8", follow);
  send(Number.MAX_SAFE_INTEGER + 1, follow);
  assert.deepEqual(updates, []);
  send("7", request);
  send("8", follow);
  assert.equal(updates[0]["follow:7"].asked, true);
  assert.equal(updates[1]["follow:8"].asked, false);
});

test("relationship check and follow target require the same identified profile and one control", () => {
  identified("Reader", "7");
  for (const title of ["Follow", "Follow back", "Following"]) {
    const doc = profile([title]);
    const following = title === "Following";
    assert.equal(read(doc), following ? "2" : "1");
    assert.equal(follow(doc, "reader", "7", !following).innerText, title);
    assert.equal(follow(doc, "reader", "7", following), null);
  }
  for (const doc of [profile([]), profile(["Requested"]), profile(["Unblock"]), profile(["Follow", "Requested"]),
      profile(["Follow", "Following"]), profile(["Following", "Following"]), profile(["Follow"], { disabled: true }),
      profile(["Follow"], { path: "/other/" }), profile(["Following"], { hidden: true }), profile(["Following"], { title: "other" })]) {
    assert.equal(read(doc), "0");
    for (const on of [true, false]) assert.equal(follow(doc, "reader", "7", on), null);
  }
  assert.equal(follow(profile(["Following"], { hidden: true }), "reader", "7", false, true).innerText, "Following");
  identified("reader", "8");
  assert.equal(read(profile(["Follow"])), "0");
  assert.equal(follow(profile(["Follow"]), "reader", "7"), null);
});
