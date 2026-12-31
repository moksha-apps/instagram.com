import assert from "node:assert/strict";
import test from "node:test";
import { identified, follow } from "../../../site/dom.ts";
import { pageEvidence } from "../../../site/evidence.ts";

function profile(labels, { path = "/reader/", title = "reader", disabled = false, hidden = false } = {}) {
  const buttons = labels.map(innerText => ({ innerText, contains: () => false,
    closest: s => disabled || hidden && s === '[aria-hidden="true"]' ? {} : null }));
  const header = { querySelectorAll: s => s === "h1,h2" ? [{ textContent: title }] : buttons };
  return { location: { pathname: path }, querySelectorAll: s => s === "main header" ? [header] : [] };
}

const read = doc => pageEvidence(doc, { target: "relationship reader 7" }).revision;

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
