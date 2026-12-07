// The system update: the release's file is checked, offered only to the phone it fits, queued once, mapped for the phone and its result logged.
import assert from "node:assert/strict";
import { cleanSystemUpdate, reportedSystem, systemAvailable, systemUpdateFor } from "../src/hub/system-update.js";
import * as H from "../src/hub/hub.js";
import * as S from "../src/hub/schedule.js";

let n = 0; const ok = (m) => { n++; console.log("  ok  " + m); };
const T0 = 1_794_000_000_000, sha = "a".repeat(64), repo = "https://github.com/durkimat/phoneguard/releases/download/image-20261208/phoneguard-update.zip";
const good = () => ({ format: 1, build: 1796668164, label: "7 December 2026", securityPatch: "2026-12-01", device: "tdgsi_arm64_ab", vendor: "Qin/vnd_X:12/SP1A/1:user/dev-keys", url: repo, size: 965789550, sha256: sha, payloadOffset: 2475, payloadSize: 965784023,
  headers: ["FILE_HASH=abc+/=", "FILE_SIZE=965784023", "METADATA_HASH=def==", "METADATA_SIZE=123"] });

// ---- the release's file ----------------------------------------------------------------------------------------------
{ const c = cleanSystemUpdate({ ...good(), extra: "dropped", headers: good().headers });
  assert.deepEqual(Object.keys(c).sort(), ["build", "device", "format", "headers", "label", "payloadOffset", "payloadSize", "securityPatch", "sha256", "size", "url", "vendor"]);
  assert.deepEqual(c, good()); assert.notEqual(c.headers, good().headers); ok("a well formed file is kept, with only the known fields"); }
{ const bad = {
    format: () => ({ format: 2 }), build: () => ({ build: 0 }), build2: () => ({ build: 1.5 }), build3: () => ({ build: "1796668164" }),
    url: () => ({ url: "https://github.com/durkimat/phoneguard/releases/download/v0.5.0/phoneguard-update.zip" }), url2: () => ({ url: "https://evil.example/image-1/x.zip" }), url3: () => ({ url: repo.replace("image-20261208", "image-20261208/../../x") }), url4: () => ({ url: "http://github.com/durkimat/phoneguard/releases/download/image-1/x.zip" }),
    size: () => ({ size: 0 }), size2: () => ({ size: 1.5 }),
    payloadOffset: () => ({ payloadOffset: 0 }), payloadSize: () => ({ payloadSize: -1 }), range: () => ({ payloadSize: 965789550 }),
    sha: () => ({ sha256: "a".repeat(63) }), sha2: () => ({ sha256: "g".repeat(64) }),
    headersShort: () => ({ headers: good().headers.slice(1) }), headersDup: () => ({ headers: [good().headers[0], good().headers[0], good().headers[2], good().headers[3]] }),
    headersBad: () => ({ headers: [...good().headers.slice(0, 3), "FILE_SIZE=12 13"] }), headersOther: () => ({ headers: [...good().headers.slice(0, 3), "OTHER=1"] }), headersEmpty: () => ({ headers: [...good().headers.slice(0, 3), "FILE_SIZE="] }), headersNotArray: () => ({ headers: "FILE_HASH=x" }),
    label: () => ({ label: "x".repeat(41) }), labelType: () => ({ label: 7 }),
    patch: () => ({ securityPatch: "2026-12" }), patch2: () => ({ securityPatch: "1 Dec 2026" }),
    device: () => ({ device: "" }), device2: () => ({ device: "d".repeat(201) }), vendor: () => ({ vendor: 5 }) };
  for (const [k, f] of Object.entries(bad)) assert.equal(cleanSystemUpdate({ ...good(), ...f() }), null, k);
  assert.equal(cleanSystemUpdate({ ...good(), label: "x".repeat(40) }).label.length, 40);   // the limit itself is allowed
  assert.equal(cleanSystemUpdate(null), null); assert.equal(cleanSystemUpdate([good()]), null); assert.equal(cleanSystemUpdate("x"), null);
  ok("a file is refused for each rule: format, build, address, sizes, checksum, the four headers, label, date, device and vendor"); }
{ const g = good(); assert.equal(cleanSystemUpdate({ ...g, size: g.payloadOffset + g.payloadSize }).size, g.payloadOffset + g.payloadSize); ok("a payload that ends exactly at the file's end is allowed"); }

// ---- what the phone reports -----------------------------------------------------------------------------------------
const phone = (build = 1796000000, extra = {}) => ({ system: { build, securityPatch: "2026-11-01", device: "tdgsi_arm64_ab", vendor: good().vendor, status: null, ...extra } });
{ assert.equal(reportedSystem({}), null); assert.equal(reportedSystem({ system: "x" }), null); ok("an older phone app that reports no system shows nothing");
  const r = reportedSystem({ system: { ...phone().system, junk: "x", status: { id: "j1", build: 5, state: "downloading", pct: 140, detail: "x\u0000y", at: 9, extra: 1 } } });
  assert.equal("junk" in r, false); assert.deepEqual(r.status, { id: "j1", build: 5, state: "downloading", pct: 100, detail: "x y", at: 9 }); ok("the phone's report keeps only its known fields; percent is held between 0 and 100");
  assert.equal(reportedSystem({ system: { ...phone().system, status: { state: "exploding" } } }).status, null); assert.equal(reportedSystem({ system: { ...phone().system, device: "d".repeat(500) } }).device.length, 200); ok("an unknown status state is dropped; long text is cut to 200 characters"); }

// ---- availability ---------------------------------------------------------------------------------------------------
{ const latest = { system: cleanSystemUpdate(good()) };
  assert.deepEqual(systemAvailable(phone(1796000000), latest),{ build: 1796668164, label: "7 December 2026", securityPatch: "2026-12-01", size: 965789550 });
  assert.equal(systemAvailable(phone(1796668164), latest), null, "same build"); assert.equal(systemAvailable(phone(1796700000), latest), null, "newer build on the phone");
  assert.equal(systemAvailable({ system: { ...phone().system, device: "other" } }, latest), null, "other device"); assert.equal(systemAvailable({ system: { ...phone().system, vendor: "Qin/other" } }, latest), null, "other vendor");
  assert.equal(systemAvailable(phone(), {}), null); assert.equal(systemAvailable({}, latest), null); ok("offered only when the build is newer and the device and vendor are the same");
  const v = systemUpdateFor({ state: phone(1796000000, { status: { id: "j", build: 1796668164, state: "installing", pct: 40, detail: "", at: 1 } }) }, latest, [{ kind: "sysupdate" }]);
  assert.equal(v.queued, true); assert.equal(v.status.pct, 40); assert.equal(v.available.build, 1796668164); assert.deepEqual(v.current, { build: 1796000000, securityPatch: "2026-11-01" });
  assert.equal(systemUpdateFor({}, latest, []), null); assert.equal(systemUpdateFor({ state: {} }, latest, []), null); assert.equal(systemUpdateFor({ state: phone() }, latest, [{ kind: "appupdate" }]).queued, false); ok("the page's view: what runs, what is offered, the phone's last report and whether an install waits; nothing for an older phone"); }

// ---- queueing -------------------------------------------------------------------------------------------------------
const latest = { system: cleanSystemUpdate(good()) }, on = { updates_enabled: true }, rt = () => ({ state: phone(), apps: [] });
{ const ch = {}; assert.throws(() => H.queueSystemUpdate(ch, rt(), latest, {}, T0), /switched off/);
  assert.throws(() => H.queueSystemUpdate(ch, { state: phone(1796700000) }, latest, on, T0), /no system update/);
  assert.throws(() => H.queueSystemUpdate({}, rt(), {}, on, T0), /no system update/);
  const c = H.queueSystemUpdate(ch, rt(), latest, on, T0, () => "sys1");
  assert.deepEqual(c, { id: "sys1", kind: "sysupdate", name: "System update 7 December 2026", url: repo, size: 965789550, sha256: sha, payloadOffset: 2475, payloadSize: 965784023, headers: good().headers, build: 1796668164, device: "tdgsi_arm64_ab", vendor: good().vendor, at: T0 });
  assert.equal(ch.commands.length, 1);
  assert.throws(() => H.queueSystemUpdate(ch, rt(), latest, on, T0), /already waiting/);
  ok("queued only when switched on and offered; one at a time, with every field the phone needs"); }
{ const ch = S.defaultChild("Her"); H.queueSystemUpdate(ch, rt(), latest, on, T0, () => "x"); const cfgCmd = S.buildConfig(ch, T0, on).appCommands[0];
  assert.deepEqual(cfgCmd, { id: "x", kind: "sysupdate", pkg: "", name: "System update 7 December 2026", url: repo, sha256: sha, size: 965789550, payloadOffset: 2475, payloadSize: 965784023, headers: good().headers, build: 1796668164, device: "tdgsi_arm64_ab", vendor: good().vendor, at: T0 });
  const plain = { ...S.defaultChild("Her"), commands: [{ id: "p", kind: "remove", pkg: "com.bad", name: "Bad", at: T0 }] }; assert.deepEqual(Object.keys(S.buildConfig(plain, T0, on).appCommands[0]).sort(), ["id", "kind", "name", "pkg", "sha256", "size", "url"]);
  ok("the phone's config carries every field of the system update; other commands are sent as before"); }

// ---- the result comes back and is logged by name ----------------------------------------------------------------------
{ const ch = {}; const c = H.queueSystemUpdate(ch, rt(), latest, on, T0, () => "sys2");
  H.mergeAppResults(ch, [["sys2", "failed", "battery low", T0 + 9]]);
  assert.equal(ch.commands.length, 0); assert.deepEqual(ch.app_log[0], [T0 + 9, "System update 7 December 2026", "sysupdate", "failed", "battery low"]); ok("the phone's failed or done result clears the job and logs it as System update <label>"); }

// ---- what the phone reports is kept clean -----------------------------------------------------------------------------
{ const ch = S.defaultChild("Her"), rt2 = H.newRuntime();
  H.mergeSync(ch, rt2, { state: { version: "0.5.1", system: { build: 5, securityPatch: "2026-11-01", device: "d", vendor: "v", status: null, evil: "x" } } }, T0);
  assert.deepEqual(rt2.state.system, { build: 5, securityPatch: "2026-11-01", device: "d", vendor: "v", status: null }); assert.equal(H.view(ch, rt2, {}, latest, T0).system_update.current.build, 5);
  H.mergeSync(ch, rt2, { state: { version: "0.5.1" } }, T0); assert.equal(H.view(ch, rt2, {}, latest, T0).system_update, null); ok("the phone's system report is stored cleaned; a phone that stops sending it shows nothing");
  H.mergeSync(ch, rt2, { state: { system: { build: 5, securityPatch: "2026-11-01", device: "d", vendor: "v", status: null } } }, T0); assert.equal(H.view(ch, rt2, {}, latest, T0).system_update.available, null); }

console.log(`system update: ${n} checks passed`);
