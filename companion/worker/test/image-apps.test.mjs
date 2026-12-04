// Updates for the apps that come with the phone's image: what a release may list, what is offered to which phone, and what is queued.
import assert from "node:assert/strict";
import { cleanImageApps, imageAppsFor, imageUpdate } from "../src/hub/image-apps.js";
import { parseReleaseJson } from "../src/hub/store.js";
import { queueImageUpdate, queueApp, view } from "../src/hub/hub.js";

let n = 0; const ok = (m) => { n++; console.log("  ok  " + m); };
const sha = "a".repeat(64), key = "b".repeat(64), other = "c".repeat(64), repo = "https://github.com/durkimat/phoneguard/";
const micro = { pkg: "com.google.android.gms", versionCode: 300, versionName: "0.4.0", url: "https://github.com/microg/GmsCore/releases/download/v0.4.0/gms.apk", sha256: sha, signer: key, size: 1000 };
const web = { pkg: "com.android.webview", versionCode: 900, versionName: "159.0", url: repo + "releases/download/v0.7.0/webview.apk", sha256: sha, signer: key, size: 1000 };

assert.deepEqual(cleanImageApps([micro, web]).map((e) => e.pkg), [micro.pkg, web.pkg]); ok("well formed entries are kept");
for (const bad of [{ pkg: "com.evil" }, { url: "https://evil.example/x.apk" }, { url: micro.url + "/../../x" }, { sha256: "zz" }, { signer: "" }, { versionCode: 0 }, { versionCode: "301" }, { size: 0 }, { size: 500 * 1024 * 1024 }, { versionName: "" }])
  assert.equal(cleanImageApps([{ ...micro, ...bad }]).length, 0, JSON.stringify(bad));
assert.equal(cleanImageApps([{ ...web, url: micro.url }]).length, 0); assert.equal(cleanImageApps(null).length, 0); ok("an unknown app, a foreign address, a bad checksum, signer, version or size is dropped; the web view only from this project");
assert.equal(parseReleaseJson({ tag: "v0.7.0", companion: { version: "0.14.0" }, imageApps: [micro, { pkg: "x" }] }).imageApps.length, 1); ok("release.json carries the list, checked");

const rt = { state: { imageApps: [{ pkg: micro.pkg, c: 200, v: "0.3.18", s: key }, { pkg: web.pkg, c: 900, v: "159.0", s: key }, { pkg: "com.evil", c: 1, v: "1", s: key }] }, apps: [] };
const latest = { imageApps: [micro, web] };
assert.deepEqual(imageAppsFor(rt, latest, { updates_enabled: true }).map((a) => [a.pkg, a.available]), [[micro.pkg, "0.4.0"], [web.pkg, ""]]); ok("only a newer version is offered, and only for the apps the phone reports");
assert.equal(imageUpdate({ state: { imageApps: [{ pkg: micro.pkg, c: 200, v: "x", s: other }] } }, latest, micro.pkg), null); assert.deepEqual(imageAppsFor({ state: {} }, latest, {}), []); ok("nothing for a phone whose copy is signed by another key, or whose app does not report");

const ch = {};
assert.throws(() => queueImageUpdate(ch, rt, latest, {}, micro.pkg, 1), /switched off/);
const c = queueImageUpdate(ch, rt, latest, { updates_enabled: true }, micro.pkg, 1, () => "id1");
assert.deepEqual([c.kind, c.pkg, c.url, c.sha256, c.size, c.name], ["appupdate", micro.pkg, micro.url, sha, 1000, "Location services (microG) 0.4.0"]);
assert.throws(() => queueImageUpdate(ch, rt, latest, { updates_enabled: true }, micro.pkg, 2), /already waiting/);
assert.throws(() => queueImageUpdate({}, rt, latest, { updates_enabled: true }, web.pkg, 1), /no update ready/);
assert.throws(() => queueApp({}, "appupdate", micro.pkg, "x", 1, { url: "https://evil.example/x.apk", sha256: sha })); ok("queued from the release's list only; the page cannot name an address of its own");
console.log(`image apps: ${n} checks passed`);
