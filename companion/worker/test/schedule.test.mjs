// The JS schedule builder must reproduce, exactly, what the Home Assistant Python code builds (golden-schedule.json), except `version`.
import assert from "node:assert/strict";
import fs from "node:fs";
import { buildConfig, canon } from "../src/hub/schedule.js";
const cases = JSON.parse(fs.readFileSync(new URL("./golden-schedule.json", import.meta.url), "utf8"));
let n = 0, bad = 0;
for (const c of cases) {
  const got = buildConfig(c.child, c.now, c.options); delete got.version;
  for (const [mid, m] of Object.entries(got.modes)) { delete m.voiceTyping; delete m.voiceCmds; delete m.whereTo; delete m.alarms; }   // Worker-only additions: the Home Assistant code has no voice settings
  try { assert.equal(canon(got), canon(c.cfg)); n++; console.log("  ok  " + c.name); }
  catch (e) { bad++; console.log("  FAIL " + c.name); for (const k of new Set([...Object.keys(got), ...Object.keys(c.cfg)])) if (canon(got[k]) !== canon(c.cfg[k])) console.log("     differs:", k, canon(got[k])?.slice(0, 300), "\n     expected:", canon(c.cfg[k])?.slice(0, 300)); }
}
// "Where to?" never changes what a mode reports: the parent's Location setting is what the phone is sent (owner, 2026-11-30)
for (const setting of ["off", "network", "gps"]) {
  const child = structuredClone(cases[0].child), mid = Object.keys(child.modes)[0]; child.modes[mid] = { ...child.modes[mid], where_to: true, location: setting };
  const sent = buildConfig(child, cases[0].now).modes[mid]; assert.deepEqual([sent.location, sent.whereTo], [setting, true]);
}
n++; console.log("  ok  Where to? leaves the Location setting as the parent chose it");
const a = buildConfig(cases[0].child, cases[0].now), b = buildConfig(cases[0].child, cases[0].now), o = buildConfig({ ...cases[0].child, override: "night" }, cases[0].now);
assert.equal(a.version, b.version); assert.notEqual(a.version, o.version); assert.ok(Number.isSafeInteger(a.version) && a.version < 2 ** 48); n++; console.log("  ok  version is stable, changes with the config, fits 48 bits");
console.log(bad ? `\n${bad} FAILED` : `\n${n} checks passed`); process.exit(bad ? 1 : 0);

// the sync schedule reaches the phone as minutes, and only once a parent has set it
{
  const { buildConfig } = await import("../src/hub/schedule.js");
  const child = (extra) => ({ tz: "Europe/London", week: {}, base: "day", modes: { day: { name: "Day", location: "gps", loc_every: 30, wa: "30", ...extra } } });
  const plain = buildConfig(child({}), Date.now()).modes.day;
  assert.equal("syncEvery" in plain, false);
  const set = buildConfig(child({ sync_every: 30, sync_loc: 0, sync_cal: 4, sync_mail: -1, sync_wa: 4 }), Date.now()).modes.day;
  assert.deepEqual([set.syncEvery, set.calEvery, set.mailEvery, set.waEvery, set.wa, set.locEvery, set.locManual], [30, 120, -1, 120, "60", 1440, true]);
  console.log("ok the sync schedule is sent in minutes");
}
