// The Core software table: one row per item the phone reports, with a state that comes from the phone's report first and the log second.
import assert from "node:assert/strict";
import { softwareView, cleanJobs } from "../src/hub/software.js";
import { cleanSystemUpdate } from "../src/hub/system-update.js";
import * as H from "../src/hub/hub.js";
import * as S from "../src/hub/schedule.js";

let n = 0; const ok = (m) => { n++; console.log("  ok  " + m); };
const T0 = 1_794_000_000_000, OWN = "io.github.durkimat.phoneguard", key = "b".repeat(64), sha = "a".repeat(64);
const repo = "https://github.com/durkimat/phoneguard/releases/download/image-20261208/phoneguard-update.zip";
const sysLatest = () => cleanSystemUpdate({ format: 1, build: 1796668164, label: "7 December 2026", securityPatch: "2026-12-01", device: "tdgsi_arm64_ab", vendor: "Qin/vnd_X:12/SP1A/1:user/dev-keys", url: repo, size: 965789550, sha256: sha, payloadOffset: 2475, payloadSize: 965784023,
  headers: ["FILE_HASH=abc+/=", "FILE_SIZE=965784023", "METADATA_HASH=def==", "METADATA_SIZE=123"] });
const webLatest = { pkg: "com.android.webview", versionCode: 950, versionName: "160.0", url: "https://github.com/durkimat/phoneguard/releases/download/v0.7.0/webview.apk", sha256: sha, signer: key, size: 1000 };
const sysState = (extra = {}) => ({ build: 1796000000, securityPatch: "2026-11-01", device: "tdgsi_arm64_ab", vendor: "Qin/vnd_X:12/SP1A/1:user/dev-keys", status: null, ...extra });
const latest = (over = {}) => ({ version: "0.6.0", url: "https://github.com/durkimat/phoneguard/releases/download/v0.6.0/p.apk", sha256: sha, checked: T0 - 1000, system: sysLatest(), imageApps: [webLatest], ...over });
const rt = (state = {}, last = T0) => ({ last_seen: last, apps: [], state: { version: "0.5.1", system: sysState(), imageApps: [{ pkg: "com.android.webview", c: 900, v: "159.0", s: key }], ...state } });
const rowOf = (v, key) => v.rows.find((r) => r.key === key);
const cmd = (kind, pkg, id = "c1", name = "Phone Guard 0.6.0", at = T0) => ({ id, kind, pkg, name, at });

// ---- which rows, in which order --------------------------------------------------------------------------------------
{ const v = softwareView(rt(), latest(), [], []);
  assert.deepEqual(v.rows.map((r) => r.key), ["system", "app", "com.android.webview"]); ok("rows: the system, Phone Guard, then the image apps the phone reports, in that order");
  assert.deepEqual(softwareView(rt({ system: undefined, version: "" }), latest(), [], []).rows.map((r) => r.key), ["com.android.webview"]); ok("no system or Phone Guard row when the phone does not report them");
  assert.deepEqual(softwareView(rt({ imageApps: [] }, 0), latest(), [], []).rows.map((r) => r.key), ["system", "app"]); assert.equal(softwareView(rt({}, 0), latest(), [], []).phone_seen, null);
  assert.equal(softwareView(rt(), latest(), [], []).phone_seen, T0); assert.equal(softwareView(rt(), latest(), [], []).checked, T0 - 1000); ok("an image app the phone does not list is not shown; phone_seen and checked are times or null"); }

// ---- installed comes from the phone's report -----------------------------------------------------------------------
{ const v = softwareView(rt(), latest(), [], [ [T0, "Phone Guard 0.5.1", "update", "done", ""] ]);
  assert.equal(rowOf(v, "system").installed, "30 November 2026, security 2026-11-01");
  assert.equal(rowOf(v, "app").installed, "0.5.1"); assert.equal(rowOf(v, "com.android.webview").installed, "159.0"); ok("the installed version is what the phone reports now, not what the log says");
  const after = softwareView(rt({ version: "0.6.0" }), latest(), [], [ [T0, "Phone Guard 0.6.0", "update", "done", ""] ]);
  assert.equal(rowOf(after, "app").installed, "0.6.0"); assert.equal(rowOf(after, "app").state, "current"); ok("once the phone reports the newest version the row is current"); }

// ---- current, available -------------------------------------------------------------------------------------------
{ const v = softwareView(rt({ version: "0.6.0", imageApps: [{ pkg: "com.android.webview", c: 950, v: "160.0", s: key }] }), latest(), [], []);
  assert.equal(rowOf(v, "app").state, "current"); assert.equal(rowOf(v, "app").newest, ""); assert.equal(rowOf(v, "com.android.webview").state, "current"); assert.equal(rowOf(v, "system").state, "available") ; ok("current when the newest is the same or none is listed; each row is its own"); }
{ const v = softwareView(rt(), latest(), [], []);
  assert.deepEqual([rowOf(v, "app").state, rowOf(v, "app").newest, rowOf(v, "app").job], ["available", "0.6.0", null]);
  assert.deepEqual([rowOf(v, "system").state, rowOf(v, "system").newest], ["available", "7 December 2026, security 2026-12-01"]);
  assert.equal(rowOf(v, "com.android.webview").newest, "160.0"); ok("available when a newer version is listed for this phone; the newest is named"); }
{ const v = softwareView(rt(), latest({ sha256: "" }), [], []); assert.equal(rowOf(v, "app").state, "available"); assert.equal(rowOf(v, "app").detail, "no checksum published yet"); ok("a release with no checksum is offered but says so"); }
{ const v = softwareView(rt({ system: sysState({ device: "other" }) }), latest(), [], []); assert.equal(rowOf(v, "system").state, "current"); assert.equal(rowOf(v, "system").newest, ""); ok("a system build for another device is not offered"); }

// ---- queued, waiting, downloading, installing ---------------------------------------------------------------------------
{ const c = cmd("update", OWN, "c1"); const v = softwareView(rt(), latest(), [c], []);
  assert.deepEqual([rowOf(v, "app").state, rowOf(v, "app").job, rowOf(v, "app").at, rowOf(v, "app").detail], ["queued", "c1", T0, ""]);
  assert.equal(rowOf(v, "system").state, "available", "other rows are unaffected"); ok("a queued command the phone has said nothing about is queued (an older phone sends no jobs)"); }
{ const c = cmd("update", OWN, "c1"); const v = softwareView(rt({ jobs: [["c1", "waiting", "no Wi-Fi", -1]] }), latest(), [c], []);
  assert.deepEqual([rowOf(v, "app").state, rowOf(v, "app").detail, rowOf(v, "app").pct], ["waiting", "no Wi-Fi", null]); ok("waiting, with the phone's reason"); }
{ const c = cmd("update", OWN, "c1"); const v = softwareView(rt({ jobs: [["c1", "downloading", "", 40]] }), latest(), [c], []); assert.deepEqual([rowOf(v, "app").state, rowOf(v, "app").pct], ["downloading", 40]); ok("downloading, with the percent the phone sent"); }
{ const c = cmd("update", OWN, "c1"); const v = softwareView(rt({ update: { job: "c1", phase: "installing", percent: 70 } }), latest(), [c], []); assert.deepEqual([rowOf(v, "app").state, rowOf(v, "app").pct], ["installing", 70]);
  const w = softwareView(rt({ update: { job: "c1", phase: "waiting", detail: "battery 20%" } }), latest(), [c], []); assert.deepEqual([rowOf(w, "app").state, rowOf(w, "app").detail], ["waiting", "battery 20%"]);
  assert.equal(rowOf(softwareView(rt({ update: { job: "other", phase: "downloading" } }), latest(), [c], []), "app").state, "queued"); ok("Phone Guard falls back to the older progress report when jobs has nothing for the job, and ignores other jobs"); }
{ const c = cmd("sysupdate", "", "s1", "System update 7 December 2026"); const v = softwareView(rt({ system: sysState({ status: { id: "s1", build: 1796668164, state: "installing", pct: 55, detail: "", at: 1 } }) }), latest(), [c], []);
  assert.deepEqual([rowOf(v, "system").state, rowOf(v, "system").pct, rowOf(v, "system").job], ["installing", 55, "s1"]); ok("the system reports its own progress from its status"); }
{ const c = cmd("appupdate", "com.android.webview", "w1", "Web view 160.0"); const v = softwareView(rt({ jobs: [["w1", "downloading", "", 12]] }), latest(), [c], []); assert.equal(rowOf(v, "com.android.webview").state, "downloading"); assert.equal(rowOf(v, "com.android.webview").job, "w1"); assert.equal(rowOf(v, "app").state, "available"); ok("an image app's job is its own row"); }
{ const c = cmd("update", OWN, "c1"); const v = softwareView(rt(), latest(), [c], []); assert.notEqual(rowOf(v, "app").state, "available"); assert.equal(rowOf(v, "app").state, "queued"); ok("a row with a job never offers a second Update: the state is the job's"); }

// ---- restart, failed --------------------------------------------------------------------------------------------
{ const v = softwareView(rt({ system: sysState({ status: { id: "s9", build: 1796668164, state: "restart", pct: 100, detail: "", at: 1 } }) }), latest(), [], []);
  assert.equal(rowOf(v, "system").state, "restart"); assert.equal(rowOf(v, "system").job, null); ok("installed and waiting for the phone to be idle: restart, with no job"); }
{ const v = softwareView(rt(), latest(), [], [ [T0, "Phone Guard 0.6.0", "update", "failed", "storage"] ]); assert.equal(rowOf(v, "app").state, "failed"); assert.equal(rowOf(v, "app").detail, "storage"); ok("failed when the last try at this newest version failed and nothing is queued"); }
{ const v = softwareView(rt(), latest(), [], [ [T0, "Phone Guard 0.5.9", "update", "failed", "old"] ]); assert.equal(rowOf(v, "app").state, "available"); ok("an old failure for another version does not count"); }
{ const v = softwareView(rt(), latest(), [], [ [T0, "Phone Guard 0.6.0", "update", "failed", "storage"], [T0 + 5, "Phone Guard 0.6.0", "update", "failed", "again"], [T0 + 9, "Phone Guard 0.6.0", "update", "done", ""] ]);
  assert.equal(rowOf(v, "app").state, "available", "the most recent try decides"); ok("the most recent try for this version decides between failed and not"); }
{ const v = softwareView(rt({ version: "0.6.0" }), latest(), [], [ [T0, "Phone Guard 0.6.0", "update", "failed", "storage"] ]); assert.equal(rowOf(v, "app").state, "current"); assert.equal(rowOf(v, "app").detail, ""); ok("failed, then installed: the row is current, not failed"); }
{ const v = softwareView(rt({}), latest(), [], [ [T0, "Web view 160.0", "appupdate", "failed", "signature"] ]); assert.equal(rowOf(v, "com.android.webview").state, "failed"); assert.equal(rowOf(v, "com.android.webview").detail, "signature"); ok("an image app's failure is shown on its own row"); }

// ---- cancelled job -----------------------------------------------------------------------------------------------------
{ const ch = { commands: [cmd("update", OWN, "c1")], app_log: [] }; H.cancelApp(ch, "c1"); const v = softwareView(rt(), latest(), ch.commands, ch.app_log);
  assert.deepEqual([rowOf(v, "app").state, rowOf(v, "app").job], ["available", null]); ok("a cancelled job goes: the row is available again and nothing is logged"); }

// ---- an old phone (no state.jobs), and the sanitising of state.jobs ---------------------------------------------------
{ assert.deepEqual(cleanJobs(undefined), []); assert.deepEqual(cleanJobs("x"), []); ok("an old phone with no jobs list gives an empty list"); }
{ const bad = [["a", "downloading", "x\u0000y", 150], ["b", "exploding", "", 1], "junk", ["c", "waiting", "d".repeat(300), -5], ["e", "installing", "", 3.5], [7, "waiting", "", 1]];
  for (let i = 0; i < 12; i++) bad.push([`j${i}`, "waiting", "", 10]);
  const c = cleanJobs(bad);
  assert.equal(c.length, 10); assert.deepEqual(c[0], ["a", "downloading", "x y", -1]);   // control characters become spaces; 150% is not a percent
  assert.deepEqual(c[1], ["c", "waiting", "d".repeat(120), -1]); assert.deepEqual(c[2], ["e", "installing", "", -1]); assert.equal(c.some((j) => j[0] === "b" || j[0] === 7), false); ok("state.jobs is sanitised: at most 10, known states only, text cut to 120, percent a whole number 0 to 100 or -1"); }
{ const ch = S.defaultChild("Her"), rt2 = H.newRuntime(); const c = { id: "c1", kind: "update", pkg: OWN, name: "Phone Guard 0.6.0", at: T0 }; ch.commands = [c];
  H.mergeSync(ch, rt2, { state: { version: "0.5.1", jobs: [["c1", "downloading", "", 33], ["zz", "exploding", "", 1]] } }, T0);
  assert.deepEqual(rt2.state.jobs, [["c1", "downloading", "", 33]]);
  const v = H.view(ch, rt2, {}, latest(), T0); assert.equal(v.software.rows.find((r) => r.key === "app").pct, 33); ok("the phone's jobs are kept clean through the sync and shown on the page's view");
  H.mergeSync(ch, rt2, { state: { version: "0.5.1" } }, T0); assert.deepEqual(rt2.state.jobs, []); assert.equal(H.view(ch, rt2, {}, latest(), T0).software.rows.find((r) => r.key === "app").state, "queued"); ok("an older phone that sends no jobs: a queued command is queued"); }

// ---- the page's view of the table is complete -----------------------------------------------------------------------
{ const v = softwareView(rt(), latest(), [], [], { updates_enabled: true }); assert.equal(v.enabled, true); assert.equal(softwareView(rt(), latest(), [], []).enabled, false);
  for (const r of v.rows) assert.deepEqual(Object.keys(r).sort(), ["at", "detail", "installed", "job", "key", "name", "newest", "pct", "state"]); ok("each row has the fields the page reads, and the switch's state is passed through"); }

console.log(`software: ${n} checks passed`);
