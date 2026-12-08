// Home Assistant API conformance (/api/ha/v1). Runs against the local dev server AFTER protocol.test.mjs, so it pairs its own phone with its own
// one-time code and makes its own keys, and leaves the server as it found it. Usage: BASE=http://127.0.0.1:8787 ADMIN=dev-admin-token node test/ha-api.test.mjs
import { COMPANION_VERSION } from "../src/version.js";
import crypto from "node:crypto";
import assert from "node:assert/strict";

const BASE = process.env.BASE ?? "http://127.0.0.1:8787", ADMIN = process.env.ADMIN ?? "dev-admin-token";
let passed = 0; const ok = (name) => { passed++; console.log("  ok  " + name); };
const KEY = /^pgk_[A-Za-z0-9_-]{40}$/;

// `auth` is the whole Authorization header value (undefined sends none). Returns the status, the parsed JSON body and the raw text.
const call = async (method, path, { auth, body, raw, headers = {} } = {}) => {
  const hdrs = { "content-type": "application/json", ...headers };
  if (auth !== undefined) hdrs.authorization = auth;
  const r = await fetch(BASE + path, { method, headers: hdrs, body: raw ?? (body !== undefined && method !== "GET" ? JSON.stringify(body) : undefined) });
  const text = await r.text(); let json = {}; try { json = JSON.parse(text); } catch { /* not JSON */ }
  return { status: r.status, body: json, text, headers: r.headers };
};
const asParent = (method, path, body) => call(method, path, { auth: `Bearer ${ADMIN}`, body });
const asKey = (key, method, path, body) => call(method, path, { auth: `Bearer ${key}`, body });
const expectErr = (r, status, what) => { assert.equal(r.status, status, `${what}: ${r.text}`); assert.equal(typeof r.body.error, "string", `${what} answers with a JSON error`); };

// ---- a phone (Android-style keys, as in protocol.test.mjs) -----------------------------------------------------------------------------
const kp = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" });
const pubB64 = kp.publicKey.export({ type: "spki", format: "der" }).toString("base64");
const encPubB64 = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" }).publicKey.export({ type: "spki", format: "der" }).toString("base64");
const sign = (msg) => crypto.sign("sha256", Buffer.from(msg), { key: kp.privateKey, dsaEncoding: "der" }).toString("base64");

console.log("Setup: a phone");
const enrol = (await asParent("POST", "/api/enrol/new")).body;
const pr = await call("POST", "/api/pair", { body: { token: enrol.token, pub: pubB64, encPub: encPubB64, model: "HA Test Phone", app: "0.19.0", nonce: crypto.randomBytes(12).toString("hex") } });
assert.equal(pr.status, 200); ok("a second phone asks to pair");
const did = (await asParent("POST", `/api/pairings/${pr.body.pairingId}/confirm`, { match: pr.body.match })).body.did;
assert.match(did, /^d[a-z0-9]{10}$/); ok("parent confirms it");

let ctr = 0;
const sync = async (payload) => {
  const n = crypto.randomBytes(12).toString("hex"), p = JSON.stringify(payload), c = ++ctr;
  const r = await call("POST", "/api/sync", { body: { v: 1, did, ctr: c, n, p, s: sign(`1|${did}|${c}|${n}|${p}`) } });
  assert.equal(r.status, 200, r.text);
  return JSON.parse(r.body.p);   // the signed answer: config (or unchanged) and appCommands inside it
};
// The phone's "anything new?" question. Returns the current revision number the server answers with.
const revision = async (rev) => { const n = crypto.randomBytes(12).toString("hex"); const r = await call("POST", "/api/check", { body: { v: 1, did, n, rev, s: sign(`1|${did}|0|${n}|check:${rev}`) } }); assert.equal(r.status, 200, r.text); return JSON.parse(r.body.p); };

const FIX_AT = Date.now() - 60_000;
const ALARM_AT = Date.now() + 8 * 3600e3, TODAY = new Date().toLocaleDateString("en-CA", { timeZone: "Europe/London" });
await sync({ state: { battery: 83, charging: true, plug: "usb", net: "wifi", alarm: ALARM_AT, ringer: "silent", version: "0.19.0", system: { build: 1733000000, securityPatch: "2026-12-01", device: "probe", vendor: "probe" }, secret_probe: "SHOULD-NOT-LEAK", email: "probe@example.com" },
  usage: { [TODAY]: { "com.example.a": 600, "com.example.b": 330 } }, loc: [[FIX_AT, 51.5072, -0.1276, 12.4, "gps", "day"]] });
ok("the phone reports a battery, charging, network, alarm, ringer, screen time, a place and a secret probe (none of which may reach Home Assistant beyond the listed fields)");

// ---- keys: making, listing, the parent-only routes ------------------------------------------------------------------------------------
console.log("Keys");
const made = [];
const mk = async (name, scope) => { const r = await asParent("POST", "/api/tokens", { name, scope }); assert.equal(r.status, 200, r.text); made.push(r.body.id); return r.body; };
const control = await mk("Home Assistant", "control"), reader = await mk("Reader", "read");
assert.match(control.key, KEY); assert.match(reader.key, KEY); assert.notEqual(control.key, reader.key); ok("a key is pgk_ and 40 base64url characters, and each one is different");
assert.deepEqual(Object.keys(control).sort(), ["id", "key", "name", "scope"]); assert.equal(control.name, "Home Assistant"); assert.equal(control.scope, "control"); assert.equal(reader.scope, "read"); ok("making a key returns its id, name, scope and key");

const list = await asParent("GET", "/api/tokens");
assert.equal(list.status, 200); assert.ok(Array.isArray(list.body)); assert.ok(list.body.length >= 2);
for (const k of list.body) assert.deepEqual(Object.keys(k).sort(), ["created", "id", "last_used", "name", "scope"]);
assert.ok(!list.text.includes(control.key) && !list.text.includes(reader.key)); assert.ok(!/hash/i.test(list.text)); ok("the list shows name, scope, created and last use, never a key or its hash");

for (const [what, body] of [["an empty name", { name: "", scope: "read" }], ["a name of 41 characters", { name: "a".repeat(41), scope: "read" }], ["a blank name", { name: "   ", scope: "read" }], ["a scope that is not read or control", { name: "x", scope: "admin" }], ["no scope", { name: "x" }]]) {
  expectErr(await asParent("POST", "/api/tokens", body), 400, `making a key with ${what}`);
}
expectErr(await call("POST", "/api/tokens", { auth: `Bearer ${ADMIN}`, raw: "not json" }), 400, "making a key from text that is not JSON");
ok("a key needs a name of 1 to 40 characters and a scope of read or control");
const forty = await mk("a".repeat(40), "read"); assert.equal(forty.name.length, 40); ok("a 40-character name is accepted");

{ // at most 10 keys
  const have = (await asParent("GET", "/api/tokens")).body.length;
  for (let i = have; i < 10; i++) await mk(`Filler ${i}`, "read");
  expectErr(await asParent("POST", "/api/tokens", { name: "Eleventh", scope: "read" }), 400, "an 11th key");
  ok("at most 10 keys");
  for (const id of made.filter((x) => x !== control.id && x !== reader.id)) assert.equal((await asParent("POST", "/api/tokens/remove", { id })).status, 200);
  made.splice(0, made.length, control.id, reader.id);   // back to the two keys used below
}

// Parent-only: a Home Assistant key (or a made-up session) opens none of the parent routes.
const parentRoutes = [["GET", "/api/tokens"], ["POST", "/api/tokens", { name: "x", scope: "read" }], ["POST", "/api/tokens/remove", { id: "nope" }], ["GET", "/api/devices"], ["GET", "/api/options"], ["GET", "/api/passkeys"], ["GET", "/api/pairings"], ["POST", "/api/enrol/new"], ["POST", `/api/devices/${did}/override`, { mode: "school" }], ["POST", "/api/session/signout-all"]];
for (const credential of [undefined, "Bearer wrong", `Bearer ${reader.key}`, `Bearer ${control.key}`, "Bearer s.AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"]) {
  for (const [method, path, body] of parentRoutes) {
    const r = await call(method, path, { auth: credential, body });
    expectErr(r, 401, `${method} ${path} with ${credential === undefined ? "no key" : credential.slice(0, 12)}`);
  }
}
ok("the parent routes (keys, devices, options, sessions) refuse every Home Assistant key and any session they make up");
assert.equal((await asParent("GET", `/api/devices/${did}/view`)).body.override, null); ok("a refused override from a key changed nothing");

// ---- a Home Assistant key works only on the Home Assistant routes ---------------------------------------------------------------------
console.log("Keys elsewhere");
const elsewhere = [["GET", "/api/version"], ["GET", "/api/info"], ["GET", "/api/pair/ABCDEFGHIJKL"], ["POST", "/api/sync"], ["POST", "/api/follow"], ["POST", "/api/check"], ["POST", "/api/voice/transcribe"], ["POST", "/api/geo/search"], ["GET", `/api/devices/${did}/view`], ["POST", `/api/devices/${did}/override`]];
for (const [method, path] of elsewhere) {
  for (const k of [control.key, reader.key]) expectErr(await asKey(k, method, path, method === "POST" ? { mode: "school", v: 1 } : undefined), 401, `${method} ${path} with a key`);
}
expectErr(await call("GET", `/api/ha/v1/state?key=${control.key}`), 401, "a key in the query string");
expectErr(await call("GET", "/api/ha/v1/state", { auth: `Basic ${control.key}` }), 401, "a key under another scheme");
ok("a Home Assistant key is refused on every other route, and cannot be sent in the address");
const after = await asParent("GET", `/api/devices/${did}/view`); assert.equal(after.body.override, null); ok("none of those changed the phone");

// ---- Home Assistant routes: who may call them ------------------------------------------------------------------------------------------
console.log("Home Assistant routes");
for (const credential of [undefined, "Bearer", `Bearer ${ADMIN}`, "Bearer pgk_short", `Bearer pgk_${"A".repeat(40)}`, `Bearer pgk_${"+".repeat(40)}`, `Bearer ${"pgk_" + crypto.randomBytes(30).toString("base64url")}`, "Bearer s.AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"]) {
  expectErr(await call("GET", "/api/ha/v1/state", { auth: credential }), 401, `state with ${credential === undefined ? "no key" : credential.slice(0, 16)}`);
}
ok("no key, the parent key, a session, a malformed or an unknown key: 401 JSON");

// ---- state ------------------------------------------------------------------------------------------------------------------------------
const state = await asKey(reader.key, "GET", "/api/ha/v1/state");
assert.equal(state.status, 200, state.text);
assert.deepEqual(Object.keys(state.body).sort(), ["companion", "phones", "version"]); assert.equal(state.body.version, 1); assert.equal(state.body.companion, COMPANION_VERSION);
assert.equal(state.headers.get("access-control-allow-origin"), null); ok("state answers version 1 with the companion version, and no CORS header");
const p = state.body.phones.find((x) => x.id === did); assert.ok(p, "our phone is listed");
assert.deepEqual(Object.keys(p).sort(), ["app", "app_update_available", "battery", "boost", "charging", "id", "last_seen", "location", "mode", "mode_name", "model", "modes", "name", "network", "next_alarm", "override", "plug", "ringer", "screen_time_today_min", "security_patch", "system_update_available", "tracking"]);
assert.equal(p.battery, 83); assert.equal(p.app, "0.19.0"); assert.equal(p.model, "HA Test Phone"); assert.equal(p.name, "HA Test Phone"); assert.equal(typeof p.last_seen, "number");
assert.equal(p.charging, true); assert.equal(p.plug, "usb"); assert.equal(p.network, "wifi"); assert.equal(p.next_alarm, ALARM_AT); assert.equal(p.ringer, "silent"); ok("the phone's charging, plug, network, next alarm and ringer are shown as the phone sent them");
assert.equal(p.screen_time_today_min, 15); assert.equal(p.security_patch, "2026-12-01"); assert.equal(p.system_update_available, false); assert.equal(p.app_update_available, false);
ok("today's screen time (in minutes), the security patch and whether an update is waiting (none here: nothing newer is listed)");
assert.equal(p.override, null); assert.equal(p.boost, null);
assert.deepEqual(p.location, { lat: 51.5072, lon: -0.1276, accuracy: 12, at: FIX_AT }); ok("a phone shows its name, model, app, battery, last check-in and last place");
assert.ok(p.modes.some((m) => m.id === "day" && m.name === "Day") && p.modes.every((m) => Object.keys(m).sort().join() === "id,name")); assert.ok(p.modes.some((m) => m.id === "school")); ok("modes are listed as id and name only");
assert.ok(p.modes.some((m) => m.id === p.mode) && p.mode_name === p.modes.find((m) => m.id === p.mode).name); ok("the current mode is one of the phone's modes, with its name");
const everything = JSON.stringify(state.body);
for (const secret of ["SHOULD-NOT-LEAK", "probe@example.com", pubB64, encPubB64]) assert.ok(!everything.includes(secret), "state must not carry " + secret.slice(0, 20));
for (const field of ["recoveryHash", "email", "whatsapp", "apps", "usage", "secret", "settings", "config", "pub", "enc_pub", "keys"]) assert.ok(!new RegExp(`"${field}"`).test(everything), `state must not carry "${field}"`);
ok("state carries nothing else: no settings, apps, usage, WhatsApp, email, secrets or keys");

// reading writes nothing but last_used (at most once every 10 minutes)
const versionBefore = (await asParent("GET", `/api/devices/${did}/config`)).body.version;
for (let i = 0; i < 3; i++) assert.equal((await asKey(reader.key, "GET", "/api/ha/v1/state")).status, 200);
assert.equal((await asParent("GET", `/api/devices/${did}/config`)).body.version, versionBefore);
const readerRow = (await asParent("GET", "/api/tokens")).body.find((k) => k.id === reader.id);
assert.ok(readerRow.last_used, "last used is recorded");
await asKey(reader.key, "GET", "/api/ha/v1/state");
assert.equal((await asParent("GET", "/api/tokens")).body.find((k) => k.id === reader.id).last_used, readerRow.last_used); ok("a read records last use (at most every 10 minutes) and changes nothing else");

// unknown paths and methods
for (const [method, path] of [["GET", "/api/ha/v1/phones"], ["POST", "/api/ha/v1/state"], ["GET", `/api/ha/v1/phones/${did}/mode`], ["GET", "/api/ha/v1/nothing"], ["POST", "/api/ha/v1/phones/dnotaphone0/mode"]]) {
  expectErr(await asKey(control.key, method, path, { mode: "day" }), 404, `${method} ${path}`);
}
ok("unknown paths and methods answer 404 JSON");

// ---- switching modes ----------------------------------------------------------------------------------------------------------------------
console.log("Modes");
const rev0 = (await revision(0)).rev;
expectErr(await asKey(reader.key, "POST", `/api/ha/v1/phones/${did}/mode`, { mode: "school" }), 403, "a read-only key changing a mode");
assert.equal((await asKey(reader.key, "GET", "/api/ha/v1/state")).body.phones.find((x) => x.id === did).override, null); ok("a read-only key cannot change a mode (403) and nothing changed");

let r = await asKey(control.key, "POST", `/api/ha/v1/phones/${did}/mode`, { mode: "school" });
assert.equal(r.status, 200, r.text); assert.deepEqual(r.body, { ok: true }); ok("a control key forces a mode: {ok: true}");
let now = (await asKey(control.key, "GET", "/api/ha/v1/state")).body.phones.find((x) => x.id === did);
assert.equal(now.override, "school"); assert.equal(now.mode, "school"); assert.equal(now.mode_name, "School/work"); ok("the state shows the forced mode");
assert.equal((await revision(rev0)).changed, true); ok("the phone is told at once (its next question sees a change)");

assert.equal((await asKey(control.key, "POST", `/api/ha/v1/phones/${did}/mode`, { mode: null })).status, 200);
assert.equal((await asKey(control.key, "GET", "/api/ha/v1/state")).body.phones.find((x) => x.id === did).override, null); ok("null goes back to the timetable");

for (const [what, raw] of [["an unknown mode", '{"mode":"nope"}'], ["an empty mode", '{"mode":""}'], ["'auto' (not a mode id)", '{"mode":"auto"}'], ["no mode", "{}"], ["a number", '{"mode":5}'], ["a list", '{"mode":["day"]}'], ["a list body", "[]"], ["text instead of an object", '"day"'], ["text that is not JSON", "day"]]) {
  expectErr(await call("POST", `/api/ha/v1/phones/${did}/mode`, { auth: `Bearer ${control.key}`, raw }), 400, `a mode request with ${what}`);
}
ok("a bad mode or body answers 400 JSON and changes nothing");
assert.equal((await asKey(control.key, "GET", "/api/ha/v1/state")).body.phones.find((x) => x.id === did).override, null);

const pad = (total) => { const pre = '{"mode":"day","pad":"', post = '"}'; return pre + "x".repeat(total - pre.length - post.length) + post; };
expectErr(await call("POST", `/api/ha/v1/phones/${did}/mode`, { auth: `Bearer ${control.key}`, raw: pad(1025) }), 400, "a body of 1025 bytes");
r = await call("POST", `/api/ha/v1/phones/${did}/mode`, { auth: `Bearer ${control.key}`, raw: pad(1024) }); assert.equal(r.status, 200, r.text);
ok("a body over 1 KB is refused and one of exactly 1 KB is taken");
expectErr(await asKey(control.key, "POST", "/api/ha/v1/phones/dnotaphone0/mode", { mode: "day" }), 404, "a mode for a phone that does not exist");
await asKey(control.key, "POST", `/api/ha/v1/phones/${did}/mode`, { mode: null });

// ---- no CORS -----------------------------------------------------------------------------------------------------------------------------
{
  const pre = await call("OPTIONS", "/api/ha/v1/state", { headers: { origin: "https://example.com", "access-control-request-method": "GET" } });
  assert.equal(pre.headers.get("access-control-allow-origin"), null);
  const get = await call("GET", "/api/ha/v1/state", { auth: `Bearer ${control.key}`, headers: { origin: "https://example.com" } });
  assert.equal(get.headers.get("access-control-allow-origin"), null); ok("no CORS headers, not even for a preflight from another site");
}

// ---- rate limit: 120 requests in 10 minutes per key ----------------------------------------------------------------------------------------
console.log("Rate limit");
{
  const limited = await mk("Limited", "read");
  for (let i = 0; i < 120; i++) { const x = await asKey(limited.key, "GET", "/api/ha/v1/state"); assert.equal(x.status, 200, `request ${i + 1}: ${x.text}`); }
  expectErr(await asKey(limited.key, "GET", "/api/ha/v1/state"), 429, "the 121st request");
  expectErr(await asKey(limited.key, "POST", `/api/ha/v1/phones/${did}/mode`, { mode: "day" }), 429, "a change after the limit");
  assert.equal((await asKey(control.key, "GET", "/api/ha/v1/state")).status, 200); ok("120 requests in 10 minutes per key, then 429; another key is not affected");
  await asParent("POST", "/api/tokens/remove", { id: limited.id });
}

// ---- revocation -----------------------------------------------------------------------------------------------------------------------------
console.log("Revocation");
const temp = await mk("Temporary", "control");
assert.equal((await asKey(temp.key, "GET", "/api/ha/v1/state")).status, 200);
const removed = await asParent("POST", "/api/tokens/remove", { id: temp.id });
assert.equal(removed.status, 200); assert.deepEqual(removed.body, { ok: true });
expectErr(await asKey(temp.key, "GET", "/api/ha/v1/state"), 401, "a removed key reading");
expectErr(await asKey(temp.key, "POST", `/api/ha/v1/phones/${did}/mode`, { mode: "day" }), 401, "a removed key changing a mode");
expectErr(await asParent("POST", "/api/tokens/remove", { id: temp.id }), 404, "removing a key twice");
ok("a removed key stops working at once, and removing it again says so");
assert.equal((await asKey(control.key, "GET", "/api/ha/v1/state")).status, 200); ok("the other keys still work");

// Ring and message: asked now, delivered at the phone's next check-in
console.log("Ring and message");
{
  const ringPath = `/api/ha/v1/phones/${did}/ring`, msgPath = `/api/ha/v1/phones/${did}/message`;
  const asks = async () => (await asParent("GET", `/api/devices/${did}/view`)).body.app_commands.filter((c) => c.kind === "ring" || c.kind === "message");
  expectErr(await asKey(reader.key, "POST", ringPath, {}), 403, "a ring from a read-only key");
  expectErr(await asKey(reader.key, "POST", msgPath, { message: "hi" }), 403, "a message from a read-only key");
  expectErr(await asKey(control.key, "POST", "/api/ha/v1/phones/dnotaphone0/ring", {}), 404, "a ring for a phone that does not exist");
  expectErr(await asKey(control.key, "POST", "/api/ha/v1/phones/dnotaphone0/message", { message: "hi" }), 404, "a message for a phone that does not exist");
  for (const raw of ["not json", "[]", '"x"']) expectErr(await call("POST", ringPath, { auth: `Bearer ${control.key}`, raw }), 400, `a ring with ${raw}`);
  for (const body of [{}, { message: 5 }, { message: "hi", title: 7 }, { message: "" }, { message: "x".repeat(201) }]) expectErr(await asKey(control.key, "POST", msgPath, body), 400, `a message with ${JSON.stringify(body).slice(0, 30)}`);
  ok("a read-only key cannot ring or message (403); unknown phones are 404; bad bodies are 400, and nothing is queued");
  assert.equal((await asks()).length, 0);

  const ringed = await asKey(control.key, "POST", ringPath, {}); assert.equal(ringed.status, 200, ringed.text); assert.deepEqual(ringed.body, { ok: true }); ok("a control key rings the phone: {ok: true}");
  assert.equal((await asKey(control.key, "POST", ringPath, {})).status, 200); assert.equal((await asks()).filter((c) => c.kind === "ring").length, 1); ok("asking again while a ring waits is not doubled");

  assert.deepEqual(await asKey(control.key, "POST", msgPath, { message: "Tea is ready", title: "Dad" }).then((x) => x.body), { ok: true });
  for (let i = 1; i < 5; i++) assert.equal((await asKey(control.key, "POST", msgPath, { message: "message " + i })).status, 200);
  expectErr(await asKey(control.key, "POST", msgPath, { message: "one too many" }), 429, "a sixth message while five wait");
  assert.equal((await asks()).filter((c) => c.kind === "message").length, 5); ok("five messages can wait; the sixth is refused with 429");
  expectErr(await asParent("POST", `/api/devices/${did}/message`, { text: "" }), 400, "the parent page's message with no text");

  // the phone's next check-in carries them, with their own fields only
  const out = await sync({ state: { battery: 83, charging: true }, usage: {} });
  const sent = out.cfg?.appCommands ?? out.config?.appCommands ?? [];
  const ringSent = sent.find((c) => c.kind === "ring"), msgSent = sent.find((c) => c.kind === "message" && c.text === "Tea is ready");
  assert.ok(ringSent, "the ring is in the phone's configuration"); assert.deepEqual(Object.keys(ringSent).sort(), ["at", "id", "kind", "name", "seconds"]); assert.equal(ringSent.seconds, 60); assert.equal(ringSent.name, "Ring the phone");
  assert.ok(msgSent, "the message is in the phone's configuration"); assert.deepEqual(Object.keys(msgSent).sort(), ["at", "from", "id", "kind", "name", "text"]); assert.equal(msgSent.from, "Dad");
  ok("the phone is sent the ring and the message with their fields");

  // the phone reports the ring done: it is logged, and the message text never is
  await sync({ state: { battery: 83 }, appResults: [[ringSent.id, "done", "rang", Date.now()]] });
  const after = await asParent("GET", `/api/devices/${did}/view`);
  assert.ok(!after.body.app_commands.some((c) => c.id === ringSent.id), "the ring is no longer waiting");
  assert.ok(after.body.app_log.some((e) => e[1] === "Ring the phone" && e[2] === "ring" && e[3] === "done"), "the ring is logged as done");
  assert.ok(!after.text.includes("Tea is ready"), "the message text appears nowhere in the parent view"); ok("a ring the phone reports on is logged as done, and no message text is kept");

  for (const c of await asks()) assert.equal((await asParent("POST", `/api/devices/${did}/apps/command/cancel`, { id: c.id })).status, 200);
  assert.equal((await asks()).length, 0); ok("the asks left over are cancelled");
}

// Track now
const trackPath = `/api/ha/v1/phones/${did}/track`, phoneNow = async () => (await asKey(control.key, "GET", "/api/ha/v1/state")).body.phones.find((x) => x.id === did);
expectErr(await asKey(reader.key, "POST", trackPath, { minutes: 5 }), 403, "tracking with a read-only key");
for (const bad of [{}, { minutes: -1 }, { minutes: 61 }, { minutes: "5" }, { minutes: 2.5 }]) expectErr(await asKey(control.key, "POST", trackPath, bad), 400, `tracking with ${JSON.stringify(bad)}`);
assert.equal((await phoneNow()).tracking, null); ok("a read-only key and bad minutes start nothing");
assert.equal((await asKey(control.key, "POST", trackPath, { minutes: 0 })).status, 200); ok("stopping when nothing runs is not an error");
assert.equal((await asKey(control.key, "POST", trackPath, { minutes: 5 })).status, 200);
assert.equal((await phoneNow()).tracking.state, "waiting"); ok("a control key asks for tracking; it waits for the phone");
assert.equal((await asKey(control.key, "POST", trackPath, { minutes: 5 })).status, 200); ok("asking again while one is under way is not an error");
assert.equal((await asKey(control.key, "POST", trackPath, { minutes: 0 })).status, 200); assert.equal((await phoneNow()).tracking, null); ok("and stops it");
expectErr(await asKey(control.key, "POST", "/api/ha/v1/phones/dnotaphone0/track", { minutes: 5 }), 404, "tracking a phone that does not exist");

// tidy: remove the keys this test made
for (const id of made) await asParent("POST", "/api/tokens/remove", { id });
const left = (await asParent("GET", "/api/tokens")).body.filter((k) => made.includes(k.id));
assert.equal(left.length, 0); expectErr(await asKey(control.key, "GET", "/api/ha/v1/state"), 401, "a key removed at the end");
ok("the keys made by this test are removed");

console.log(`\n${passed} checks passed`);
