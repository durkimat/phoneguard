// What the parent is told about the phone's position (src/page/location-text.js), and what is kept of the phone's reports (src/hub/location-tries.js).
import assert from "node:assert/strict";
import { describe, reason, sourcesLine, sourceName, settleLine, metres } from "../src/page/location-text.js";
import * as LT from "../src/hub/location-tries.js";
import * as H from "../src/hub/hub.js";
import * as S from "../src/hub/schedule.js";
import { splitRough } from "../src/page/track.js";
let n = 0; const ok = (m) => { n++; console.log("  ok  " + m); };
const T = Date.UTC(2026, 10, 30, 14, 30), MIN = 60_000, H1 = 3_600_000;
const fix = (agoMin, acc, prov = "gps") => [T - agoMin * MIN, 51.75, -0.34, acc, prov, "gps"];
const attempt = (agoMin, r, extra = {}) => ({ t: T - agoMin * MIN, r, mode: "gps", ...extra });
const say = (o) => describe({ lastSeen: T - 4 * MIN, now: T, ...o });

// how a GPS search's wait went (agreed 2026-12-01)
{
  const first = { acc: 10, apart: 78, wait: 24 };
  let d = say({ fix: fix(3, 8), tries: [attempt(3, "fresh", { taken: T - 3 * MIN, settled: true, first })] });
  assert.match(d.detail, /^Waited 24 s after the first GPS fix, until readings agreed\. The first \(phone's estimate 10 m\) was 78 m from the one sent\. Phone checked in/);
  d = say({ fix: fix(3, 8), tries: [attempt(3, "fresh", { taken: T - 40 * MIN, settled: true, first })] }); assert.doesNotMatch(d.detail, /Waited/); // another search's wait
  assert.match(settleLine({ settled: false, first: { acc: 40, apart: 0, wait: 12 } }), /had not settled when time ran out, 12 s.*less than 1 m from/);
  assert.equal(settleLine({ r: "fresh" }), "");
  const kept = LT.clean({ t: T, r: "fresh", settled: true, first: { acc: 10.4, apart: 77.6, wait: 24, lat: 1 } });
  assert.deepEqual([kept.settled, kept.first], [true, { acc: 10, apart: 78, wait: 24 }]);
  for (const bad of [{ settled: "yes", first }, { settled: true, first: { acc: -1, apart: 2, wait: 3 } }, { settled: true, first: "x" }, { first }]) assert.equal(LT.clean({ t: T, r: "fresh", ...bad }).first, undefined);
  assert.equal(sourceName("fused", { network: "absent" }), "GPS (passed on by Android)"); assert.equal(sourceName("fused", { network: "on" }), "Android's combined source"); assert.equal(sourceName("fused"), "Android's combined source");
  ok("a GPS search's wait is kept and told; the combined source is named for what it is");
}

// the owner's table (the plan, 2026-11-30)
let d = say({ fix: fix(3, 12), tries: [attempt(3, "fresh")] }); assert.equal(d.line, "Phone's estimate: about 12 m · GPS · taken 3 min ago"); assert.equal(d.level, "ok"); ok("a precise position");
d = say({ fix: fix(3, 800, "network"), tries: [attempt(3, "fresh")] }); assert.equal(d.line, "Approximate. Phone's estimate: about 800 m · network · taken 3 min ago"); assert.equal(d.level, "rough"); ok("an approximate position");
d = say({ fix: fix(120, 20), tries: [attempt(4, "old", { why: "timeout", secs: 90, seen: 3, used: 0, taken: T - 120 * MIN })] });
assert.match(d.line, /^Couldn't get a new position\. Last known position: 2 h ago \(phone's estimate: about 20 m\)\.$/); assert.match(d.detail, /No new position in 90 seconds\. GPS listed 3 satellites, some of which may have had no signal, and could use 0\. Tried 4 min ago\. Phone checked in 4 min ago\./); assert.equal(d.level, "bad"); ok("only an old position, said as old");
d = say({ tries: [attempt(4, "none", { why: "timeout", secs: 90, seen: 0, used: 0 })] }); assert.match(d.line, /^Location unavailable\. No new position in 90 seconds\. GPS listed no satellites\.$/);
assert.match(reason({ why: "timeout", secs: 90, seen: 34, sig: 3, top: 22, used: 0 }), /signal from 3 satellites \(strongest 22 dB-Hz.*weak\) and could use 0\./); assert.match(reason({ why: "timeout", secs: 90, seen: 34, sig: 0, top: 0, used: 0 }), /no signal from any satellite/);
assert.equal(LT.clean({ t: T, r: "none", sig: 3, top: 22 }).top, 22); assert.match(d.detail, /Phone checked in 4 min ago/); ok("no position at all: the phone was reached, and why");
d = say({ fix: fix(300, 10), tries: [], lastSeen: T - 80 * MIN }); assert.match(d.line, /^Phone hasn't checked in since \d\d:\d\d\.$/); assert.match(d.detail, /5 h ago/); ok("no recent contact");
assert.doesNotMatch(say({ fix: fix(100, 10), lastSeen: T - 100 * MIN, every: 240 }).line, /checked in since/); assert.match(say({ fix: fix(700, 10), lastSeen: T - 700 * MIN, every: 240 }).line, /checked in since/); ok("a four-hour interval is not called out of contact between its reports");

d = say({ fix: fix(30, 15), tries: [attempt(2, "none", { why: "off" })] }); assert.match(d.line, /Couldn't get a new position.*30 min ago/); assert.match(d.detail, /switched off/); ok("a failed search after an earlier good position shows both");
d = say({ fix: fix(1, 15), tries: [attempt(10, "none", { why: "timeout", secs: 90 })] }); assert.equal(d.level, "ok"); ok("a position newer than the last failure wins");
d = say({ fix: fix(3, 15), tries: undefined }); assert.equal(d.level, "ok"); assert.match(say({ fix: null }).line, /No position has arrived yet/); ok("an older app, which reports no searches, still reads sensibly");
assert.equal(say({ fix: fix(3, 15), expected: false }).level, "off"); ok("location off in this mode is not a fault");
assert.match(reason({ why: "no_source", mode: "network" }), /low accuracy does not use GPS/); assert.match(reason({ why: "permission" }), /not allowed/); assert.match(reason({ why: "error" }), /failed/);
assert.equal(sourcesLine({ gps: "on", network: "absent", fused: "off" }), "Location sources on this phone: GPS on, network not on this phone, Android's combined switched off."); assert.equal(metres(2300), "2.3 km"); ok("reasons and the sources line");

// what the companion keeps: untrusted input, no duplicates, the newest twenty
assert.equal(LT.clean({ t: 1, r: "wrong" }), null); assert.equal(LT.clean(null), null);
assert.deepEqual(LT.clean({ t: T, r: "none", why: "<script>", mode: "x", secs: -1, src: { gps: "on", evil: "yes", network: "maybe" }, extra: 1 }), { t: T, r: "none", mode: "gps", src: { gps: "on" } }); ok("a report is cleaned: only known words and numbers are kept");
let kept = LT.merge([], Array.from({ length: 30 }, (_, i) => attempt(30 - i, "none"))); assert.equal(kept.length, 20); assert.equal(kept.at(-1).t, T - MIN);
kept = LT.merge(kept, [attempt(1, "none")]); assert.equal(kept.length, 20); ok("the newest twenty are kept, and one sent twice is kept once");

// through a sync and the parent view; an old position keeps the time it was taken
const ch = S.defaultChild("Sam"), rt = H.newRuntime(); H.updateChild(ch, { override: "day" }, T - 3 * H1); ch.modes.day.location = "gps"; ch.modes.day.loc_every = 15;
H.mergeSync(ch, rt, { state: { version: "0.6.9", locSources: { gps: "on", network: "absent", fused: "on" } }, loc: [[T - 26 * H1, 51.7, -0.3, 40, "gps", "gps", T]], locTry: [attempt(0, "old", { why: "timeout", secs: 90 })] }, T);
let v = H.view(ch, rt, {}, null, T); assert.equal(v.device.fix[0], T - 26 * H1); assert.equal(v.device.fix.length, 6); assert.equal(v.device.tries.length, 1); assert.deepEqual(v.device.sources, { gps: "on", network: "absent", fused: "on" });
H.mergeSync(ch, rt, { state: {} }, T + MIN); assert.equal(H.view(ch, rt, {}, null, T + MIN).device.tries.length, 1); ok("reports and sources reach the parent view; an old position is not made to look new");

// warnings: failing (looking, finding nothing) is told apart from reporting that has stopped
rt.loc_since = T - 3 * H1; let w = H.view(ch, rt, {}, null, T + MIN).location_alert; assert.equal(w.kind, "failing"); assert.equal(w.attempt.why, "timeout");
rt.last_seen = T + 2 * H1; w = H.view(ch, rt, {}, null, T + 2 * H1).location_alert; assert.equal(w.kind, "missing"); ok("repeated failures and stopped reporting are different warnings");

const pt = (m, acc) => [T + m * MIN, 51.7, -0.3, acc, "network", "gps"];
let s = splitRough([pt(0, 10), pt(1, 900), pt(2, 150), pt(3, 201)]); assert.deepEqual([s.route.length, s.rough.length, s.onlyRough], [2, 2, false]);
s = splitRough([pt(0, 900), pt(1, 500)]); assert.deepEqual([s.route.length, s.rough.length, s.onlyRough], [2, 2, true]); ok("rough positions are kept out of the route, unless a day has nothing else");
console.log(`\n${n} checks passed`);
