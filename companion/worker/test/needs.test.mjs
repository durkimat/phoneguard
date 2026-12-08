// The family page's "Needs you" list (src/page/needs-model.js): what is listed, and where each item goes.
import assert from "node:assert/strict";
import { needsYou } from "../src/page/needs-model.js";

let n = 0; const ok = (name) => { n++; console.log("  ok  " + name); };

// nothing waiting: the list is empty, so the page hides it
assert.deepEqual(needsYou({}), []); ok("nothing to decide gives an empty list");
assert.deepEqual(needsYou({ phones: [{ did: "d1", name: "Alex" }], views: { d1: { pending_apps: [], software: { rows: [{ name: "Spotify", state: "current" }] } } } }), []); ok("a phone with nothing new or outdated adds nothing");

// a pairing is listed first, with the model the phone reported
const pairing = needsYou({ pairings: [{ id: "p1", model: "Qin J36" }, { id: "p2" }] });
assert.deepEqual(pairing, [{ kind: "pairing", id: "p1", model: "Qin J36" }, { kind: "pairing", id: "p2", model: "A phone" }]); ok("each waiting phone pairing is listed, with a default name");

// new apps: one item per phone, labelled, going to that phone's Apps tab
const phones = [{ did: "d1", name: "Alex" }, { did: "d2", name: "Sam" }, { did: "d3" }];
const views = { d2: { pending_apps: [{ pkg: "com.duo", label: "Duolingo" }, { pkg: "x.y" }], software: { rows: [] } }, d3: { pending_apps: [], software: { rows: [] } } };
const apps = needsYou({ phones, views });
assert.deepEqual(apps, [{ kind: "apps", did: "d2", name: "Sam", labels: ["Duolingo", "x.y"], tab: "apps", focus: "Apps and modes" }]); ok("new apps are listed per phone and go to its Apps tab");
assert.equal(needsYou({ phones: [{ did: "d3" }], views: { d3: { pending_apps: [] } } }).length, 0); ok("a phone without a software report is skipped");

// software: only updates ready to ask for (not ones already queued or with a reason they cannot run), going to Core software
const sw = needsYou({ phones: [{ did: "d1", name: "Alex" }], views: { d1: { software: { rows: [
  { name: "Phone Guard", newest: "0.17.0", state: "available" }, { name: "Spotify", newest: "9.0", state: "available", job: "j1" },
  { name: "System", newest: "", state: "available", detail: "waiting" }, { name: "Aurora", state: "current" }] } } } });
assert.deepEqual(sw, [{ kind: "software", did: "d1", name: "Alex", names: ["Phone Guard 0.17.0"], tab: "phone", focus: "Core software" }]); ok("only updates that can be asked for are listed, going to Core software");

// companion: shown only when the caller says a newer one exists
assert.equal(needsYou({ companion: { version: "0.17.0", mine: "0.16.1", url: "https://github.com/x" } }).at(-1).kind, "companion"); ok("a newer companion release is listed");
assert.deepEqual(needsYou({ companion: null }), []); ok("no companion item when the caller has none");

// the order: pairings, then each phone in its order, then the companion
const all = needsYou({ pairings: [{ id: "p1" }], phones: [{ did: "d2", name: "Sam" }], views: { d2: { pending_apps: [{ label: "A" }] } }, companion: { version: "1.0.0" } });
assert.deepEqual(all.map((x) => x.kind), ["pairing", "apps", "companion"]); ok("items keep a fixed order");

console.log(`\n${n} checks passed`);
