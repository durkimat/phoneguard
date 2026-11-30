// "Track now": how a request waits, runs, is extended or stopped, and ends (src/hub/follow.js).
import assert from "node:assert/strict";
import * as F from "../src/hub/follow.js";
let n = 0; const ok = (m) => { n++; console.log("  ok  " + m); };
const T = 1_800_000_000_000, S = 1000, M = 60_000;
const on = (f, leftS, ranS = 0, extra = {}) => ({ follow: { id: f.id, state: "on", left: leftS, ran: ranS }, ...extra });

let f = F.ask(null, 15, T, "a1"); assert.deepEqual(F.status(f, T + M), { state: "waiting", id: "a1", mins: 15, asked: T, lapses: T + 60 * M }); assert.deepEqual(F.forPhone(f, T + M), { id: "a1", mins: 15 }); ok("a request waits for the phone and goes with its next reply");
for (const bad of [0, -1, 181, "x", undefined]) assert.throws(() => F.ask(null, bad, T, "z"), /minutes/);
assert.equal(F.status(f, T + 60 * M).state, "expired"); assert.equal(F.forPhone(f, T + 60 * M), null); assert.equal(F.status(f, T + 91 * M).state, "none"); ok("a request the phone has not received in an hour lapses and is no longer sent");

// the phone receives it 20 minutes later: the clock starts then
f = F.receive(f, on(f, 15 * 60, 1), T + 20 * M); let s = F.status(f, T + 21 * M);
assert.equal(s.state, "tracking"); assert.equal(s.until, T + 35 * M); assert.equal(s.left, 14 * M); assert.equal(s.started, T + 20 * M - 1000); ok("the time starts when the phone receives it, not when it was asked");
assert.throws(() => F.ask(f, 5, T + 21 * M, "a2"), /already/);

f = F.extend(f, 15, T + 22 * M); assert.equal(f.mins, 30); assert.equal(F.status(f, T + 22 * M).until, T + 50 * M); assert.deepEqual(F.forPhone(f, T + 22 * M), { id: "a1", mins: 30 });
ok("extending moves the end and is sent to the phone");
{ let g = f; while (g.mins < 180) g = F.extend(g, 60, T + 22 * M); assert.equal(g.mins, 180); assert.throws(() => F.extend(g, 15, T + 22 * M), /at most 3 hours/); ok("never more than three hours at a time"); }

const fix = (t, acc = 9, lat = 51.75) => [t, lat, -0.34, acc, "gps", "track"];
f = F.receive(f, on(f, 25 * 60, 300, { loc: [fix(T + 24 * M), fix(T + 24 * M + 10 * S, 500), fix(T + 24 * M + 20 * S, 12, 51.751), [1, 2], "x"], battery: 61, locTry: [{ t: T + 24 * M, r: "none", why: "timeout" }] }), T + 25 * M);
assert.deepEqual(f.fix.slice(0, 4), [T + 24 * M + 20 * S, 51.751, -0.34, 12]); assert.equal(f.trail.length, 2); assert.equal(f.battery, 61); assert.equal(f.tries.length, 1); assert.equal(F.forParent(f, T + 25 * M).trail.length, 2); ok("positions give the newest fix and a trail without the rough ones");
assert.equal(F.receive(f, { follow: { id: "other", state: "done" } }, T + 26 * M).report.state, "on"); assert.equal(F.receive(null, on(f, 5), T), null); ok("a report for another request changes nothing");

let stopping = F.stop(f, T + 26 * M); assert.equal(F.status(stopping, T + 26 * M).state, "stopping"); assert.deepEqual(F.forPhone(stopping, T + 26 * M), { id: "a1", mins: 30, stop: true });
stopping = F.receive(stopping, { follow: { id: "a1", state: "done", left: 0, ran: 400 } }, T + 26 * M + 15 * S);
assert.equal(F.status(stopping, T + 27 * M).state, "ended"); assert.equal(stopping.trail, undefined); assert.equal(F.forPhone(stopping, T + 27 * M), null); assert.equal(F.status(stopping, T + 60 * M).state, "none"); ok("stop reaches the phone; when it says done, it is over and the trail is dropped");
assert.equal(F.status(f, f.report.until + 1 * M).state, "tracking"); assert.equal(F.status(f, f.report.until + 3 * M).state, "ended"); assert.equal(F.forPhone(f, f.report.until + 3 * M), null); ok("with no more news it ends at its time: the phone stops by itself");

let w = F.stop(F.ask(null, 5, T, "b1"), T + M); assert.equal(F.status(w, T + 2 * M).state, "ended"); assert.equal(F.status(w, T + 2 * M).cancelled, true);
assert.deepEqual(F.forPhone(w, T + 2 * M), { id: "b1", mins: 5, stop: true }); ok("cancelling a waiting request still tells a phone that may just have received it to stop");
w = F.receive(w, on(w, 280, 20), T + 2 * M); assert.equal(F.status(w, T + 2 * M).state, "stopping"); assert.throws(() => F.stop(null, T), /not being tracked/); assert.throws(() => F.extend(null, 5, T), /nothing/);

const rt = { fix: fix(T), locTries: [], last_seen: T, state: { battery: 90, version: "0.6.11" } };
F.overlay(rt, { fix: fix(T + 5 * M, 7), seen: T + 5 * M, battery: 55 }); assert.equal(rt.fix[0], T + 5 * M); assert.equal(rt.last_seen, T + 5 * M); assert.deepEqual(rt.state, { battery: 55, version: "0.6.11" });
F.overlay(rt, { fix: fix(T - M), seen: T - M, battery: 1 }); assert.equal(rt.fix[0], T + 5 * M); assert.equal(rt.state.battery, 55); ok("the newest news wins in every view; older news changes nothing");

const { followText, canFollow, countdown, CHOOSING_NOTE } = await import("../src/page/follow-text.js");
assert.deepEqual(["0.6.9", "0.6.11", "0.6.12", "0.7.0", "1.0.0", ""].map(canFollow), [false, true, true, true, true, false]); assert.deepEqual([countdown(760_000), countdown(0), countdown(-5), countdown(3_725_000)], ["12:40", "0:00", "0:00", "1:02:05"]); ok("which apps can be tracked, and the countdown");
let w2 = followText({ state: "waiting", asked: T - 3 * M, mins: 15 }, T - 9 * M, T); assert.equal(w2.tag, "Waiting for phone"); assert.equal(w2.note, "Asked 3 min ago for 15 minutes. The phone last checked in 9 min ago.");
w2 = followText({ state: "tracking", until: T + 760_000, heard: T - 10 * S, mins: 15 }, T, T); assert.equal(w2.tag, "Tracking · 12:40 left"); assert.match(w2.note, /every 15 seconds/);
assert.match(followText({ state: "tracking", until: T + M, heard: T - 5 * M }, T, T).note, /No update since 5 min ago.*stops by itself/); assert.match(followText({ state: "stopping", heard: T }, T, T).note, /next update/);
assert.match(followText({ state: "expired" }, T, T).note, /lapsed/); assert.match(followText({ state: "ended", at: T - 2 * M }, T, T).note, /ended 2 min ago/); assert.equal(followText(undefined, T, T).kind, "idle"); assert.match(CHOOSING_NOTE, /much longer if it is asleep/); ok("what is said in each state");
console.log(`\n${n} checks passed`);
