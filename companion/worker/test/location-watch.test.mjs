// The stale-location warning (src/hub/location-watch.js).
import assert from "node:assert/strict";
import * as W from "../src/hub/location-watch.js";
let n = 0; const ok = (m) => { n++; console.log("  ok  " + m); };
const T = 1_800_000_000_000, MIN = 60_000, H = 60 * MIN;
const cfg = { modes: { day: { location: "gps", locEvery: 15 }, night: { location: "off", locEvery: 30 }, live: { location: "network", locEvery: 0 }, slow: { location: "network", locEvery: 240 } } };
const fix = (t) => [t, 51.7, -0.3, 20, "gps", "gps"];
// a phone that checks in every 15 minutes from `from` to `to`, in one mode
const run = (rt, mode, from, to) => { for (let t = from; t <= to; t += 15 * MIN) { W.track(rt, cfg, mode, t, rt.last_seen ? t - rt.last_seen : 0); rt.last_seen = t; } };

{ const rt = { fix: fix(T - 14 * 24 * H) };
  run(rt, "day", T, T + 45 * MIN); assert.equal(W.warning(rt, cfg, "day", T + 50 * MIN), null);
  run(rt, "day", T + 60 * MIN, T + 60 * MIN);
  const w = W.warning(rt, cfg, "day", T + 61 * MIN); assert.deepEqual([w.kind, w.mode, w.every, w.last_fix, w.accuracy], ["missing", "day", 15, T - 14 * 24 * H, "gps"]);
  ok("two weeks without a position on a forced mode is said, once the hour's wait is over"); }

{ const rt = {}; run(rt, "day", T, T + 2 * H); assert.equal(W.warning(rt, cfg, "day", T + 2 * H).last_fix, null); ok("a phone that has never sent a position is warned about too"); }

{ const rt = { fix: fix(T + 100 * MIN) }; run(rt, "day", T, T + 2 * H); assert.equal(W.warning(rt, cfg, "day", T + 2 * H), null); assert.equal(W.warning(rt, cfg, "day", T + 100 * MIN + 59 * MIN), null);
  ok("a recent position means no warning"); }

{ const rt = { fix: fix(T) }; run(rt, "day", T, T + H); run(rt, "night", T + 75 * MIN, T + 12 * H); assert.equal(W.warning(rt, cfg, "night", T + 12 * H), null); assert.equal(rt.loc_since, undefined);
  run(rt, "day", T + 12 * H + 15 * MIN, T + 12 * H + 15 * MIN); assert.equal(W.warning(rt, cfg, "day", T + 12 * H + 20 * MIN), null);
  ok("after a night with location off, the morning is not a warning"); }

{ const rt = { fix: fix(T) }; run(rt, "day", T, T); // then switched off for a day
  const gone = W.warning(rt, cfg, "day", T + 24 * H); assert.equal(gone.kind, "silent"); assert.equal(gone.last_seen, T);
  ok("a phone that has stopped checking in is told apart");
  run(rt, "day", T + 24 * H, T + 24 * H); assert.equal(W.warning(rt, cfg, "day", T + 24 * H + 5 * MIN), null);
  run(rt, "day", T + 24 * H + 15 * MIN, T + 26 * H); assert.equal(W.warning(rt, cfg, "day", T + 26 * H).kind, "missing");
  ok("on coming back it is given the full wait again, then warned about if positions still do not come"); }

{ const rt = { fix: fix(T) }; for (let t = T; t <= T + 10 * H; t += 90 * MIN) { W.track(rt, cfg, "day", t, rt.last_seen ? t - rt.last_seen : 0); rt.last_seen = t; }
  assert.equal(W.warning(rt, cfg, "day", T + 9 * H + 1 * MIN)?.kind, "missing"); ok("a phone that sleeps and checks in only every hour and a half still gets warned about"); }

{ assert.equal(W.warnAfterMs(15), H); assert.equal(W.warnAfterMs(0), H); assert.equal(W.warnAfterMs(5), H); assert.equal(W.warnAfterMs(240), 16 * H);
  const rt = { fix: fix(T), last_seen: T + 15 * H, loc_since: T }; assert.equal(W.warning(rt, cfg, "slow", T + 15 * H), null); assert.equal(W.warning(rt, cfg, "slow", T + 17 * H).kind, "missing"); assert.equal(W.warning(rt, cfg, "slow", T + 32 * H).kind, "silent");
  assert.equal(W.warning({ loc_since: T, last_seen: T + 61 * MIN }, cfg, "live", T + 61 * MIN).every, 0); ok("the wait follows the interval: an hour at least, four reports for long ones"); }

{ const rt = { loc_since: T }; assert.equal(W.warning(rt, cfg, "nosuch", T + 99 * H), null); assert.equal(W.warning({}, cfg, "day", T), null); assert.equal(W.expected(cfg, "night"), null); ok("nothing is said where no position is asked for"); }

// through the parent view, and the words
{ const S = await import("../src/hub/schedule.js"), Hub = await import("../src/hub/hub.js"), { locationWarning } = await import("../src/page/ui.js");
  const ch = S.defaultChild("Sam"), rt = Hub.newRuntime(); Hub.updateChild(ch, { override: "day" }, T); ch.modes.day.location = "gps"; ch.modes.day.loc_every = 15;
  assert.equal(Hub.view(ch, rt, {}, null, T).location_alert, null); assert.equal(rt.loc_since, T);
  rt.last_seen = T + 2 * H; const a = Hub.view(ch, rt, {}, null, T + 2 * H).location_alert; assert.deepEqual([a.kind, a.mode, a.every, a.last_fix], ["missing", "day", 15, null]);
  assert.equal(a.name, "Day");
  ok("the parent view carries the warning for a forced mode");
  Hub.mergeSync(ch, rt, { state: {}, loc: [[T + 2 * H, 51.7, -0.3, 12, "gps", "day"]] }, T + 2 * H); assert.equal(Hub.view(ch, rt, {}, null, T + 2 * H + MIN).location_alert, null); ok("a position clears it");
  ch.modes.day.location = "off"; ch.modes.day.where_to = false; assert.equal(Hub.view(ch, rt, {}, null, T + 30 * H).location_alert, null); assert.equal(rt.loc_since, undefined); ok("switching location off ends the wait");
  const now = Date.now(), base = { mode: "day", accuracy: "gps", every: 15, last_fix: now - 14 * 86400_000, last_seen: now - 5 * MIN };
  assert.match(locationWarning({ ...base, kind: "missing" }, "0.6.4", "Day"), /14 days ago.*still checking in \(5 min ago\).*Day mode asks for one every 15 minutes.*Update the phone app/);
  assert.match(locationWarning({ ...base, kind: "missing" }, "0.6.9", "Day"), /has not said it is looking\. Try restarting/);
  assert.doesNotMatch(locationWarning({ ...base, kind: "missing", last_fix: null }, "0.10.0", "Day"), /Update/);
  assert.match(locationWarning({ ...base, kind: "failing", attempt: { t: now - 4 * MIN, r: "none", why: "timeout", secs: 90, seen: 0, mode: "gps" } }, "0.6.9", "Day"), /looking \(last tried 4 min ago\).*No new position in 90 seconds.*no satellites/);
  assert.match(locationWarning({ ...base, kind: "silent", last_seen: now - 3 * H }), /last checked in 3 h ago.*switched off/);
  ok("the words say whether the phone is still checking in, and what to try"); }

console.log(`${n} checks passed`);
