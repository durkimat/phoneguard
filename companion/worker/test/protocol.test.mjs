// Conformance test: plays the PHONE (Android-style keys: SPKI public key, DER signatures, via node:crypto, independent of the Worker's WebCrypto code)
// and the PARENT (bearer token). Usage: BASE=http://127.0.0.1:8787 ADMIN=dev-admin-token node test/protocol.test.mjs
import crypto from "node:crypto";
import assert from "node:assert/strict";
import { seal } from "../src/seal.js";
import { openSealed } from "./helpers/open-sealed.mjs";

const BASE = process.env.BASE ?? "http://127.0.0.1:8787", ADMIN = process.env.ADMIN ?? "dev-admin-token";
let passed = 0; const ok = (name) => { passed++; console.log("  ok  " + name); };

const api = async (method, path, { body, parent } = {}) => {
  const r = await fetch(BASE + path, { method, headers: { "content-type": "application/json", ...(parent ? { authorization: `Bearer ${parent === true ? ADMIN : parent}` } : {}) }, body: body ? JSON.stringify(body) : undefined });
  return { status: r.status, body: await r.json().catch(() => ({})) };
};

// --- the phone ---
const kp = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" });
const pubB64 = kp.publicKey.export({ type: "spki", format: "der" }).toString("base64");
const encKp = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" });
const encPubB64 = encKp.publicKey.export({ type: "spki", format: "der" }).toString("base64");
const encPrivB64 = encKp.privateKey.export({ type: "pkcs8", format: "der" }).toString("base64");
const sign = (msg) => crypto.sign("sha256", Buffer.from(msg), { key: kp.privateKey, dsaEncoding: "der" }).toString("base64");
const verifyServer = (pubSpki, msg, sigB64) => crypto.verify("sha256", Buffer.from(msg), { key: crypto.createPublicKey({ key: Buffer.from(pubSpki, "base64"), format: "der", type: "spki" }), dsaEncoding: "der" }, Buffer.from(sigB64, "base64"));
const matchNumber = (token, pub) => { const h = crypto.createHash("sha256").update(`${token}:${pub}`).digest(); return String(h.readUInt32BE(0)).slice(-4).padStart(4, "0"); };

console.log("Pairing");
const info = (await api("GET", "/api/info")).body;
assert.equal(info.v, 1); assert.ok(info.serverKey); ok("server key published");

assert.equal((await api("POST", "/api/enrol/new")).status, 401); ok("parent endpoints need the parent token");
assert.equal((await api("POST", "/api/enrol/new", { parent: "wrong" })).status, 401); ok("wrong parent token rejected");

const enrol = (await api("POST", "/api/enrol/new", { parent: true })).body;
assert.equal(enrol.token.length, 10); assert.equal(enrol.serverKey, info.serverKey); ok("parent creates a one-time token (10 chars, carries the server key)");

const nonce = crypto.randomBytes(12).toString("hex");
const badTok = await api("POST", "/api/pair", { body: { token: "AAAAAAAAAA", pub: pubB64, nonce } });
assert.equal(badTok.status, 403); ok("unknown token rejected");

const pr = await api("POST", "/api/pair", { body: { token: enrol.token, pub: pubB64, encPub: encPubB64, model: "Qin J36", app: "0.4.0", nonce } });
assert.equal(pr.status, 200); const phoneMatch = matchNumber(enrol.token, pubB64);
assert.equal(pr.body.match, phoneMatch); ok(`phone and server derive the same 4-digit number (${phoneMatch})`);

assert.equal((await api("GET", `/api/pair/${pr.body.pairingId}`)).body.status, "pending"); ok("pairing stays pending until the parent confirms");
const pend = (await api("GET", "/api/pairings", { parent: true })).body;
assert.equal(pend.length, 1); assert.equal(pend[0].model, "Qin J36"); ok("parent sees the pending phone");

assert.equal((await api("POST", `/api/pairings/${pr.body.pairingId}/confirm`, { parent: true, body: { match: "0000" === phoneMatch ? "1111" : "0000" } })).status, 409); ok("wrong match number refused");
const conf = (await api("POST", `/api/pairings/${pr.body.pairingId}/confirm`, { parent: true, body: { match: phoneMatch } })).body;
assert.match(conf.did, /^d[a-z0-9]{10}$/); assert.match(conf.recoveryKey, /^([A-Z0-9]{4}-){5}[A-Z0-9]{4}$/); ok("parent confirms; device id and one-time recovery key issued");

const done = (await api("GET", `/api/pair/${pr.body.pairingId}`)).body;
assert.equal(done.status, "confirmed");
const r = done.reply;
assert.equal(r.n, nonce); assert.equal(r.did, conf.did);
assert.ok(verifyServer(info.serverKey, `${r.v}|${r.did}|${r.n}|${r.t}|${r.p}`, r.s)); ok("phone verifies the server's signed reply (nonce echoed)");
const first = JSON.parse(r.p);
assert.equal(first.recoveryHash, crypto.createHash("sha256").update(conf.recoveryKey).digest("hex")); ok("phone receives only the recovery key's hash");
assert.equal(first.configVersion, 1);

assert.equal((await api("POST", "/api/pair", { body: { token: enrol.token, pub: pubB64, nonce } })).status, 403); ok("token is single-use (second pairing refused)");

console.log("Sync");
let ctr = 0;
const sync = async (state, { c = ++ctr, signWith = sign, did = conf.did } = {}) => {
  const n = crypto.randomBytes(12).toString("hex"), p = JSON.stringify(state);
  const res = await api("POST", "/api/sync", { body: { v: 1, did, ctr: c, n, p, s: signWith(`1|${did}|${c}|${n}|${p}`) } });
  return { ...res, n };
};
const s1 = await sync({ battery: 83, mode: "day", app: "0.4.0" });
assert.equal(s1.status, 200); assert.equal(s1.body.n, s1.n);
assert.ok(verifyServer(info.serverKey, `1|${s1.body.did}|${s1.body.n}|${s1.body.t}|${s1.body.p}`, s1.body.s)); ok("signed sync works; reply signed and nonce-bound");

assert.equal((await sync({ x: 1 }, { c: 1 })).status, 409); ok("replayed counter rejected");
assert.equal((await sync({ x: 1 }, { c: 0 })).status, 409); ok("old counter rejected");
const other = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" });
assert.equal((await sync({ x: 1 }, { c: 50, signWith: (m) => crypto.sign("sha256", Buffer.from(m), { key: other.privateKey, dsaEncoding: "der" }).toString("base64") })).status, 403); ok("signature from another key rejected");
assert.equal((await sync({ x: 1 }, { c: 51, did: "dnotadevice" })).status, 403); ok("unknown device rejected");
assert.equal((await sync({ x: 1 })).status, 200); ok("counter may skip ahead (phone persists it before sending)");

console.log("Config and parent controls");
const D = `/api/devices/${conf.did}`, post = (sub, body) => api("POST", `${D}/${sub}`, { parent: true, body });
const ov = await post("override", { mode: "school" });
assert.equal(ov.status, 200); assert.equal(ov.body.version, 2); ok("parent forces a mode (override): config version 2");
const s2 = await sync({ battery: 80 });
const p2 = JSON.parse(s2.body.p); assert.equal(p2.configVersion, 2); assert.equal(p2.config.override, "school"); assert.equal(p2.config.version, 2); assert.equal(p2.cfgh.length, 12); ok("phone picks it up on the next sync (server set the version and a hash)");
assert.deepEqual(p2.cmds, []); assert.equal(p2.boost, null); ok("sync reply carries boost (none) and commands (none)");
const devs = (await api("GET", "/api/devices", { parent: true })).body;
assert.equal(devs[0].state.battery, 80); assert.ok(devs[0].last_seen > 0); assert.equal(devs[0].override, "school"); assert.equal(devs[0].mode_now, "school"); ok("parent sees last-seen, reported state, override and the mode now");
assert.equal(devs[0].location_alert, null); assert.equal((await api("GET", `${D}/view`, { parent: true })).body.location_alert, null); ok("both parent reads carry the location warning (none while nothing is overdue)");
assert.equal((await post("override", { mode: "nonsense" })).status, 400); assert.equal((await post("override", { mode: "auto" })).status, 200); ok("an unknown mode is refused; 'auto' returns to the timetable");

const b1 = await post("boost", { mode: "day", minutes: 15 }); assert.equal(b1.status, 200); assert.equal(b1.body.boost.mode, "day");
const sB = JSON.parse((await sync({ battery: 79 })).body.p); assert.equal(sB.boost.mode, "day"); assert.ok(sB.boost.until > Date.now()); ok("boost reaches the phone in the sync reply (mode and expiry)");
const b2 = await post("boost", { mode: "day", minutes: 15 }); assert.ok(b2.body.boost.until >= b1.body.boost.until + 14 * 60_000); ok("pressing boost again adds time");
assert.equal((await post("boost", { mode: "nope", minutes: 5 })).status, 400); await post("boost/cancel", {}); assert.equal(JSON.parse((await sync({ battery: 78 })).body.p).boost, null); ok("boost cancel and unknown boost mode");

assert.equal((await post("holiday", { from: "2026-12-19", until: "2027-01-04" })).status, 200); assert.equal((await api("GET", `${D}/view`, { parent: true })).body.holiday.until, "2027-01-04"); ok("holiday dates saved");
const patch = await post("child", { patch: { restrictions: ["no_config_vpn"], whatsapp: { all: false, allowed: ["+441234"] }, radio_stations: [{ name: "BBC", url: "https://x/y" }] } });
assert.equal(patch.status, 200); const cfgNow = JSON.parse((await sync({ battery: 77 })).body.p).config; assert.deepEqual(cfgNow.restrictions, ["no_config_vpn"]); assert.deepEqual(cfgNow.whatsapp.allowed, ["+441234"]); assert.equal(cfgNow.radioStations[0].name, "BBC"); ok("settings edits reach the phone's config");
const badPatch = await post("child", { patch: { week: { 1: [[0, 100, "ghost"]] } } }); assert.equal(badPatch.status, 400); assert.match(badPatch.body.error, /does not have/);
assert.equal((await post("child", { patch: { modes: { day: { wa: "weird" } } } })).status, 400); ok("invalid settings are refused with a readable reason");
const verBefore = (await api("GET", "/api/devices", { parent: true })).body[0].version; await post("child", { patch: { tz: "Mars/Olympus" } }); assert.equal((await api("GET", "/api/devices", { parent: true })).body[0].version, verBefore); ok("a refused change does not bump the version");

const sA = JSON.parse((await sync({ battery: 76, cfgVersion: 9999 }, {})).body.p); assert.equal(sA.config ?? null, null); assert.equal(sA.unchanged, true); ok("nothing changed: 'unchanged' (no config re-sent)");
const sFull1 = JSON.parse((await sync({ state: { battery: 70, version: "0.3.18", mode: "day" }, apps: [{ pkg: "a.one", label: "One" }, { pkg: "a.two", label: "Two" }], cfgh: "stale" })).body.p); assert.ok(sFull1.config); ok("full report: a different config hash gets the config");
const v1 = (await api("GET", `${D}/view`, { parent: true })).body; assert.equal(v1.apps.length, 2); assert.deepEqual(v1.pending_apps, []); assert.equal(v1.device.version, "0.3.18"); ok("the phone's apps are listed and not 'new' at the first report");
await sync({ state: { battery: 70, version: "0.3.18" }, apps: [{ pkg: "a.one", label: "One" }, { pkg: "a.two", label: "Two" }, { pkg: "a.new", label: "New" }], usage: { "2026-11-14": { "a.one": 120 } }, labels: { "a.one": "One" }, loc: [[Date.now(), 51.75, -0.34, 20, "gps", "day"]], power: [[Date.now(), 80, 2000000, 0, 0, 1, "day", 4, 1, 0, 300, 0, "t"]] });
const v2 = (await api("GET", `${D}/view`, { parent: true })).body; assert.deepEqual(v2.pending_apps.map((a) => a.pkg), ["a.new"]); assert.equal(v2.usage["2026-11-14"]["a.one"], 120); assert.equal(v2.device.fix[1], 51.75); assert.equal(v2.power.level, 80); ok("a new app is pending; usage, position and battery are kept");
assert.equal((await post("apps/approve", { pkg: "a.new", modes: ["day", "night"] })).status, 200); const v3 = (await api("GET", `${D}/view`, { parent: true })).body; assert.deepEqual(v3.pending_apps, []); assert.ok(v3.modes.night.allow.includes("a.new")); ok("approving an app ticks it in the chosen modes");
await post("apps/mode", { pkg: "a.two", mode: "school", allowed: true }); assert.ok((await api("GET", `${D}/view`, { parent: true })).body.modes.school.allow.includes("a.two"));
await post("apps/mode-all", { mode: "school", allowed: false }); assert.ok(!(await api("GET", `${D}/view`, { parent: true })).body.modes.school.allow.includes("a.two")); await post("apps/dismiss", { pkg: "a.one" }); ok("per-app, select-all and dismiss work");
const cmd = await post("apps/command", { kind: "remove", pkg: "com.bad.app", name: "Bad" }); assert.equal(cmd.status, 200); const sC = JSON.parse((await sync({ state: { battery: 70 }, cfgh: "x" })).body.p); assert.ok(sC.config.appCommands.some((c) => c.pkg === "com.bad.app" && c.kind === "remove")); ok("an app removal reaches the phone's config");
const au = sC.config.appCommands.find((c) => c.pkg === "com.aurora.store"); assert.equal(au.kind, "install"); assert.equal(au.url, "https://f-droid.org/repo/com.aurora.store_76.apk"); assert.match(au.sha256, /^fd9c75d9/); ok("a newly approved phone has the app store install waiting, from the pinned address");
assert.equal((await post("apps/command", { kind: "install", pkg: "com.evil.app", url: "https://evil.example/a.apk", sha256: "0".repeat(64) })).status, 400); assert.equal((await post("apps/command", { kind: "install", pkg: "com.aurora.store" })).status, 400); ok("nothing else can be installed from here, and the store is not queued twice");
await sync({ state: { battery: 70 }, appResults: [[cmd.body.command.id, "done", "removed", Date.now()]], cfgh: "x" }); const v4 = (await api("GET", `${D}/view`, { parent: true })).body; assert.equal(v4.app_commands.filter((c) => c.pkg !== "com.aurora.store").length, 0); assert.equal(v4.app_log[0][3], "done"); ok("the phone's result finishes the job and is logged");
{ const w = await post("apps/command", { kind: "remove", pkg: "com.cancel.me", name: "Cancel me" }); assert.equal(w.status, 200); const id = w.body.command.id; const c = await post("apps/command/cancel", { id }); assert.equal(c.status, 200, JSON.stringify(c.body)); const v = (await api("GET", `${D}/view`, { parent: true })).body; assert.ok(!v.app_commands.some((x) => x.id === id)); ok("a waiting app job can be cancelled from the parent page (the route has three parts)"); }
assert.equal((await post("apps/command", { kind: "remove", pkg: "io.github.durkimat.phoneguard", name: "x" })).status, 400); ok("Phone Guard itself cannot be removed from here");
assert.equal((await api("POST", "/api/options", { parent: true, body: { spotify_client_id: "nope" } })).status, 400); assert.equal((await api("POST", "/api/options", { parent: true, body: { spotify_client_id: "A1B2C3D4E5F60718293A4B5C6D7E8F90" } })).body.spotify_client_id, "a1b2c3d4e5f60718293a4b5c6d7e8f90"); assert.equal(JSON.parse((await sync({ state: { battery: 70 }, cfgh: "x" })).body.p).config.spotifyClientId, "a1b2c3d4e5f60718293a4b5c6d7e8f90"); ok("the Spotify Client ID is a family option and reaches every phone's config");
assert.equal((await post("update", {})).status, 400); await api("POST", "/api/options", { parent: true, body: { updates_enabled: true } }); assert.equal((await post("update", {})).status, 400); ok("updates are off until switched on, and need a known release");
{ const one = (await api("GET", "/api/devices", { parent: true })).body[0]; assert.match(one.badge.colour, /^#[0-9a-f]{6}$/); assert.equal(one.badge.pic, undefined); assert.ok(one.location && "fix" in one.location && Array.isArray(one.location.tries)); assert.equal(typeof one.location.expected, "boolean"); assert.ok(one.mode_name); ok("the family page's details come with the list of phones");
  const pic = "data:image/jpeg;base64,/9j/4AAQSkZJRg=="; assert.equal((await post("badge", { pic, colour: "#2f7d4f" })).status, 200); assert.deepEqual((await api("GET", "/api/devices", { parent: true })).body[0].badge, { colour: "#2f7d4f", pic }); assert.equal((await api("GET", `${D}/view`, { parent: true })).body.badge.pic, pic);
  assert.equal((await post("badge", { pic: "https://evil.example/x.png" })).status, 400); assert.equal((await api("POST", `${D}/badge`, { body: { pic } })).status, 401);
  assert.ok(!JSON.stringify(JSON.parse((await sync({ battery: 70, cfgVersion: 0 })).body.p)).includes("/9j/4AAQ")); ok("a picture and colour are saved for the parent page, checked, and never sent to the phone"); }
assert.equal((await post("rename", { name: "Elowen's phone" })).status, 200); assert.equal((await api("GET", "/api/devices", { parent: true })).body[0].name, "Elowen's phone"); ok("rename");

const sU = await sync({ battery: 78, cfgVersion: 9999 });
const pU = JSON.parse(sU.body.p); assert.equal(pU.unchanged, true); assert.equal(pU.config, undefined); ok("an older-style phone that already has the version gets 'unchanged'");
const sOld = await sync({ battery: 77, cfgVersion: 1 });
assert.ok(JSON.parse(sOld.body.p).config); ok("an older phone version gets the full config");

console.log("Track now");
{ const follow = async (payload, { c = ++ctr, signWith = sign, tag = "follow:" } = {}) => { const n = crypto.randomBytes(12).toString("hex"), p = JSON.stringify(payload); const res = await api("POST", "/api/follow", { body: { v: 1, did: conf.did, ctr: c, n, p, s: signWith(`1|${conf.did}|${c}|${n}|${tag}${p}`) } }); if (res.status === 200) { assert.ok(verifyServer(info.serverKey, `1|${res.body.did}|${res.body.n}|${res.body.t}|${res.body.p}`, res.body.s)); res.p = JSON.parse(res.body.p); } return res; };
  const full = async () => JSON.parse((await sync({ state: { battery: 70, version: "0.6.11" }, cfgh: "x" })).body.p);
  const one = async () => (await api("GET", "/api/devices", { parent: true })).body[0];
  assert.equal((await full()).follow, undefined); assert.equal((await one()).follow.state, "none");
  assert.equal((await api("POST", `${D}/follow`, { body: { minutes: 15 } })).status, 401); assert.equal((await post("follow", { minutes: 999 })).status, 400); assert.equal((await post("follow/stop", {})).status, 400); ok("only a parent can ask, for a sensible time");
  assert.equal((await post("follow", { minutes: 15 })).status, 200); assert.equal((await one()).follow.state, "waiting");
  const s1 = await full(); assert.match(s1.follow.id, /^f[a-z0-9]{10}$/); assert.equal(s1.follow.mins, 15); ok("the request goes to the phone with its next check-in");
  const t0 = Date.now();
  const r1 = await follow({ follow: { id: s1.follow.id, state: "on", left: 900, ran: 0 }, loc: [[t0, 51.75, -0.34, 7, "gps", "track"]], battery: 66 });
  assert.equal(r1.status, 200); assert.deepEqual(r1.p.follow, { id: s1.follow.id, mins: 15 }); assert.ok(Number.isInteger(r1.p.rev));
  let d = await one(); assert.equal(d.follow.state, "tracking"); assert.equal(d.follow.trail.length, 1); assert.equal(d.location.fix[0], t0); assert.equal(d.location.expected, true); assert.equal(d.state.battery, 66);
  assert.equal((await api("GET", `${D}/view`, { parent: true })).body.device.fix[0], t0); ok("a small signed update gives the parent page the position, trail and battery, and the history keeps it");
  assert.equal((await follow({ follow: {} }, { c: 1 })).status, 409); assert.equal((await follow({ follow: {} }, { tag: "" })).status, 403); assert.equal((await follow({ follow: {} }, { signWith: (x) => sign(x + "!") })).status, 403); ok("a replayed or wrongly signed update is refused, and a check-in's signature will not do");
  assert.equal((await post("follow/extend", { minutes: 15 })).status, 200); const r2 = await follow({ follow: { id: s1.follow.id, state: "on", left: 890, ran: 10 } }); assert.equal(r2.p.follow.mins, 30);
  assert.equal((await post("follow/stop", {})).status, 200); const r3 = await follow({ follow: { id: s1.follow.id, state: "on", left: 1780, ran: 20 } }); assert.equal(r3.p.follow.stop, true); ok("extend and stop reach the phone with its next update");
  const r4 = await follow({ follow: { id: s1.follow.id, state: "done", left: 0, ran: 30 } }); assert.equal(r4.p.follow, null); d = await one(); assert.equal(d.follow.state, "ended"); assert.equal(d.follow.trail, undefined); assert.equal((await full()).follow, undefined); ok("once the phone says it has stopped, nothing more is sent");
  await post("follow", { minutes: 5 }); await post("follow/stop", {}); const c2 = await full(); assert.equal(c2.follow.stop, true); assert.equal((await one()).follow.state, "ended"); ok("a cancelled request is not started"); }

console.log("Sealed credentials");
const encKey = (await api("GET", `/api/devices/${conf.did}/enckey`, { parent: true })).body.encKey;
assert.equal(encKey, encPubB64); ok("parent can fetch the phone's encryption key (separate from its signing key)");
const secret = "spotify-refresh-token-AQBq9f...long-value-1234567890";
const sealed = await seal({ recipientSpki: encKey, did: conf.did, name: "spotify.refresh", plaintext: secret });
const saved = await post("secret", { name: "spotify.refresh", sealed });
assert.equal(saved.status, 200); assert.equal((await post("secret", { name: "spotify.refresh", sealed: { alg: "none" } })).status, 400); ok("parent stores a secret sealed in the browser (a malformed one is refused)");
const s3 = await sync({ battery: 79 });
const got = JSON.parse(s3.body.p).config.secrets["spotify.refresh"];
assert.ok(!JSON.stringify(s3.body).includes("AQBq9f")); ok("the plaintext never appears in what the Worker stores or relays");
assert.equal(openSealed({ encPrivatePkcs8: encPrivB64, did: conf.did, name: "spotify.refresh", sealed: got }), secret); ok("phone (node:crypto) opens it and gets the exact secret");
assert.throws(() => openSealed({ encPrivatePkcs8: encPrivB64, did: "dsomeoneelse", name: "spotify.refresh", sealed: got })); ok("cannot be replayed onto another device");
assert.throws(() => openSealed({ encPrivatePkcs8: encPrivB64, did: conf.did, name: "email.password", sealed: got })); ok("cannot be moved to another secret slot");
const flipped = { ...got, ct: Buffer.from(got.ct, "base64").map((b, i) => i === 3 ? b ^ 1 : b).toString("base64") };
assert.throws(() => openSealed({ encPrivatePkcs8: encPrivB64, did: conf.did, name: "spotify.refresh", sealed: flipped })); ok("any tampering with the ciphertext is detected");

console.log("Parent page");
const page = await fetch(BASE + "/"); const pageText = await page.text();
assert.equal(page.status, 200); assert.match(page.headers.get("content-type"), /text\/html/); assert.match(pageText, /<script type="module" src="\/app\.js">/); ok("the parent page is served at /");
assert.match(page.headers.get("content-security-policy"), /default-src 'self'/); assert.equal(page.headers.get("referrer-policy"), "no-referrer"); assert.equal(page.headers.get("cache-control"), "no-store"); ok("page has CSP, no-referrer and no-store headers");
for (const f of ["/app.js", "/timetable.js"]) { const r = await fetch(BASE + f); assert.equal(r.status, 200); assert.match(r.headers.get("content-type"), /javascript/); } ok("page scripts are served as JavaScript");
const g = await fetch(BASE + "/guide"); assert.equal(g.status, 200); assert.match(await g.text(), /How Phone Guard works/); ok("the how-it-works guide is served at /guide");
assert.equal((await fetch(BASE + "/nope")).status, 404); ok("unknown paths are 404");
assert.equal((await api("GET", `/api/devices/${conf.did}/config`)).status, 401); ok("reading a phone's settings needs the parent token");
const gc = (await api("GET", `/api/devices/${conf.did}/config`, { parent: true })).body; assert.ok(gc.version >= 1 && gc.config.modes && gc.config.segments); ok("parent can read a phone's current settings and version");
assert.equal((await api("GET", "/api/devices/dnosuchdevice/config", { parent: true })).status, 404); ok("unknown phone -> 404");

console.log("Token limits");
const e2 = (await api("POST", "/api/enrol/new", { parent: true })).body;
for (let i = 0; i < 3; i++) await api("POST", "/api/pair", { body: { token: e2.token, pub: "not-a-key", nonce } });
assert.equal((await api("POST", "/api/pair", { body: { token: e2.token, pub: pubB64, nonce } })).status, 429); ok("a token allows only a few tries");

console.log("Location history");
await post("track/clear", {});   // earlier checks already stored a position
const nowT = Date.now(), fx = (minAgo, lat, lon, acc = 20) => [nowT - minAgo * 60_000, lat, lon, acc, "gps", "day"];
await sync({ state: { battery: 60 }, loc: [fx(30, 51.75, -0.34), fx(20, 51.751, -0.341), fx(10, 51.752, -0.342), fx(5, 999, 0), fx(4, 51.7, -0.3, -5), ["bad"], [nowT - 8 * 86400_000, 51.0, 0.0, 10, "gps", "day"]], cfgh: "x" });
const tr = (await api("GET", `${D}/track`, { parent: true })).body;
assert.equal(tr.points.length, 3); assert.ok(tr.points.every((q, i) => i === 0 || q[0] > tr.points[i - 1][0])); assert.equal(tr.retention_days, 7); ok("every valid position is stored (not just the newest); bad ones and ones older than the retention are dropped");
await sync({ state: { battery: 60 }, loc: [fx(20, 51.751, -0.341), fx(2, 51.753, -0.343)], cfgh: "x" }); assert.equal((await api("GET", `${D}/track`, { parent: true })).body.points.length, 4); ok("a repeated position is not stored twice");
const win = (await api("GET", `${D}/track?from=${nowT - 12 * 60_000}&to=${nowT}`, { parent: true })).body; assert.equal(win.points.length, 2); ok("the history can be asked for a time window");
const thin = (await api("GET", `${D}/track?max=2`, { parent: true })).body; assert.ok(thin.points.length < 4 && thin.points.length >= 2); assert.equal(thin.thinned, true); assert.equal(thin.points.at(-1)[0], tr.points.at(-1)[0] === thin.points.at(-1)[0] ? tr.points.at(-1)[0] : (await api("GET", `${D}/track`, { parent: true })).body.points.at(-1)[0]); ok("a long history is thinned for the map, always keeping the last position");
assert.equal((await api("POST", "/api/options", { parent: true, body: { history_days: 5 } })).status, 400); ok("only 0, 1, 3, 7 or 14 days can be chosen");
await api("POST", "/api/options", { parent: true, body: { history_days: 1 } }); assert.equal((await api("GET", `${D}/track`, { parent: true })).body.retention_days, 1); ok("the retention can be shortened");
assert.equal((await post("track/clear", {})).status, 200); assert.equal((await api("GET", `${D}/track`, { parent: true })).body.points.length, 0); ok("clear deletes the stored history");
await api("POST", "/api/options", { parent: true, body: { history_days: 0 } }); await sync({ state: { battery: 60 }, loc: [fx(1, 51.75, -0.34)], cfgh: "x" }); assert.equal((await api("GET", `${D}/track`, { parent: true })).body.points.length, 0); assert.equal((await api("GET", `${D}/view`, { parent: true })).body.device.fix[1], 51.75); ok("with history off nothing is stored, but the latest position is still shown");
await api("POST", "/api/options", { parent: true, body: { history_days: 7 } });
assert.equal((await api("GET", `${D}/track`)).status, 401); ok("the history needs the parent key");

console.log("Backup");
{ const sha = (b) => crypto.createHash("sha256").update(b).digest("hex");
  const upload = async (bytes, { info = { contacts: 2, texts: 3, secret: "x" }, tamper = false, c = ++ctr } = {}) => {
    const n = crypto.randomBytes(12).toString("hex"), head = JSON.stringify({ epk: "QUJD", salt: "QUJD", iv: "QUJD" }), inf = JSON.stringify(info);
    const s = sign(`1|${conf.did}|${c}|${n}|backup:${sha(`${head}\n${inf}`)}:${sha(bytes)}`);
    const sent = tamper ? Buffer.from([...bytes].map((x) => x ^ 1)) : bytes;
    const r = await fetch(BASE + "/api/phone/backup", { method: "POST", headers: { "content-type": "application/octet-stream", "x-backup-head": head, "x-backup-info": inf, "x-pg-v": "1", "x-pg-did": conf.did, "x-pg-ctr": String(c), "x-pg-n": n, "x-pg-s": s }, body: sent });
    return { status: r.status, body: await r.json().catch(() => ({})) };
  };
  const fetchBack = async (id) => {
    const c = ++ctr, n = crypto.randomBytes(12).toString("hex");
    const r = await fetch(BASE + "/api/phone/restore", { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ v: 1, did: conf.did, ctr: c, n, s: sign(`1|${conf.did}|${c}|${n}|restore:${id}`), id }) });
    return { status: r.status, head: r.headers.get("x-backup-head"), did: r.headers.get("x-backup-did"), bytes: Buffer.from(await r.arrayBuffer()) };
  };
  const big = crypto.randomBytes(1_300_000);   // three stored pieces
  assert.equal((await upload(big)).status, 403); ok("nothing is taken before backup is set up");
  assert.equal((await api("GET", "/api/backup")).status, 401); ok("the backup list needs the parent key");
  assert.equal((await post("child", { patch: { backup: true } })).status, 200);
  const withKey = JSON.parse((await sync({ state: { battery: 50 }, cfgh: "x" })).body.p).config; assert.ok(withKey.backup.key.length > 80); ok("ticking backup makes the key and gives the phone the public half");
  await post("child", { patch: { backup: true } }); assert.equal(JSON.parse((await sync({ state: { battery: 50 }, cfgh: "x" })).body.p).config.backup.key, withKey.backup.key); ok("the key is made once");
  assert.equal((await upload(big, { tamper: true })).status, 403); ok("changed bytes fail the signature");
  const up = await upload(big); assert.equal(up.status, 200); ok("a backup is stored");
  const listed = (await api("GET", "/api/backup", { parent: true })).body;
  assert.equal(listed.list.length, 1); assert.deepEqual(listed.list[0].info, { contacts: 2, texts: 3 }); assert.equal(listed.list[0].size, big.length); ok("the parent sees when it was made and the counts");
  assert.ok(!JSON.stringify(listed).includes("priv") && listed.key === undefined); ok("the key is not sent to the page");
  assert.equal((await fetchBack(up.body.id)).status, 403); ok("a phone cannot fetch a backup nobody asked it to restore");
  assert.equal((await post("restore", { id: "bnothing" })).status, 400);
  assert.equal((await post("restore", { id: up.body.id })).status, 200);
  const asked = JSON.parse((await sync({ state: { battery: 50 }, cfgh: "x" })).body.p).config.restore; assert.equal(asked.id, up.body.id); assert.ok(asked.n);
  const priv = openSealed({ encPrivatePkcs8: encPrivB64, did: conf.did, name: "backup.key", sealed: asked.key });
  const mine = crypto.createPrivateKey({ key: Buffer.from(await priv, "base64"), format: "der", type: "pkcs8" });
  assert.equal(crypto.createPublicKey(mine).export({ type: "spki", format: "der" }).toString("base64"), withKey.backup.key); ok("the restore reaches the phone with the matching private key sealed to it");
  const back = await fetchBack(up.body.id); assert.equal(back.status, 200); assert.ok(back.bytes.equals(big)); assert.equal(back.did, conf.did); assert.equal(JSON.parse(back.head).epk, "QUJD"); ok("the phone gets the same bytes back");
  await sync({ state: { battery: 50, backup: { last: Date.now(), restore: { n: asked.n, ok: true, contacts: 2 } } }, cfgh: "x" });
  const after = JSON.parse((await sync({ state: { battery: 50 }, cfgh: "x" })).body.p).config; assert.equal(after.restore, undefined);
  assert.equal((await api("GET", `${D}/view`, { parent: true })).body.restored.contacts, 2); ok("once done it is not asked again and the page hears what was added");
  assert.equal((await post("backup/now", {})).status, 200); assert.ok(JSON.parse((await sync({ state: { battery: 50 }, cfgh: "x" })).body.p).config.backup.now > 0); ok("back up now reaches the phone");
  assert.equal((await api("POST", "/api/backup/delete", { parent: true, body: { id: up.body.id } })).status, 200); assert.equal((await api("GET", "/api/backup", { parent: true })).body.list.length, 0); ok("a backup can be deleted");
  await post("child", { patch: { backup: false } }); assert.equal((await upload(Buffer.from("abc"))).status, 403); ok("turned off, nothing more is taken");
}

console.log("Email and calendars");
{ const open2 = (sealed, name) => openSealed({ encPrivatePkcs8: encPrivB64, did: conf.did, name, sealed });
  const gm = { address: "parent@example.com", imap: { host: "imap.gmail.com", port: 993, security: "ssl" }, smtp: { host: "smtp.gmail.com", port: 465, security: "ssl" } };
  const sealedPw = await seal({ recipientSpki: encPubB64, did: conf.did, name: "email.password", plaintext: "abcd efgh ijkl mnop" });
  assert.equal((await post("email", { email: gm, sealedPassword: sealedPw })).status, 200);
  const cfgE = JSON.parse((await sync({ battery: 50, cfgVersion: 0 })).body.p).config; assert.equal(cfgE.email.address, "parent@example.com"); assert.equal(cfgE.email.secret, "email.password"); assert.equal(open2(cfgE.secrets["email.password"], "email.password"), "abcd efgh ijkl mnop"); ok("an email account reaches the phone with its password sealed; the phone's key opens it");
  assert.ok(!JSON.stringify((await api("GET", `${D}/view`, { parent: true })).body).includes("abcd efgh")); assert.equal((await api("GET", `${D}/view`, { parent: true })).body.email_password_set, true); ok("the parent view never contains the password, only that one is set");
  assert.equal((await post("email", { email: { ...gm, address: "nope" } })).status, 400); ok("a bad email setting is refused");
  const sealedUrl = await seal({ recipientSpki: encPubB64, did: conf.did, name: "calendar.x", plaintext: "https://calendar.google.com/calendar/ical/abc/private-123/basic.ics" });
  assert.equal((await post("calendar/add", { name: "Family", sealedUrl })).status, 200);
  const cfgC = JSON.parse((await sync({ battery: 50, cfgVersion: 0 })).body.p).config; assert.equal(cfgC.calendars.length, 1); assert.equal(cfgC.calendars[0].name, "Family"); assert.ok(!JSON.stringify(cfgC.calendars).includes("calendar.google.com")); ok("a calendar is listed by name only; its private link is sealed");
  const wrongSlot = await seal({ recipientSpki: encPubB64, did: conf.did, name: "calendar.other", plaintext: "x" }); assert.throws(() => open2(wrongSlot, "calendar." + cfgC.calendars[0].id)); ok("a link sealed for one slot cannot be opened as another");
  const cid = cfgC.calendars[0].id; assert.equal((await post("calendar/remove", { id: cid })).status, 200); const cfgC2 = JSON.parse((await sync({ battery: 50, cfgVersion: 0 })).body.p).config; assert.ok(!cfgC2.calendars && !cfgC2.secrets?.["calendar." + cid]); ok("removing a calendar removes its sealed link from the config");
  const sealedPin = await seal({ recipientSpki: encPubB64, did: conf.did, name: "lock.pin", plaintext: "4821" });
  assert.equal((await post("lock", { op: "set", sealed: sealedPin })).status, 200);
  const cfgL = JSON.parse((await sync({ battery: 50, cfgVersion: 0 })).body.p).config; assert.deepEqual(cfgL.lock, { rev: 1, op: "set", secret: "lock.pin" }); assert.equal(open2(cfgL.secrets["lock.pin"], "lock.pin"), "4821");
  assert.ok(JSON.stringify((await api("GET", `${D}/view`, { parent: true })).body).match(/"4821"|[^0-9]4821[^0-9]/) === null); assert.equal((await post("lock", { op: "set" })).status, 400);
  assert.equal((await post("lock", { op: "clear" })).status, 200); const cfgL2 = JSON.parse((await sync({ battery: 50, cfgVersion: 0 })).body.p).config; assert.equal(cfgL2.lock.rev, 2); assert.ok(!cfgL2.secrets?.["lock.pin"]); ok("a screen-lock PIN reaches the phone sealed; clear removes it; the parent view never holds it");
  assert.equal((await post("email/clear", {})).status, 200); assert.ok(!JSON.parse((await sync({ battery: 50, cfgVersion: 0 })).body.p).config.email); ok("clearing email removes the account");
  assert.equal((await post("secret", { name: "email.password", sealed: { alg: "none" } })).status, 400); }

console.log("Voice");
{ const voice = async (wav, mode = "dictation", { c = ++ctr, signWith = sign, hashOf = wav, headers = {} } = {}) => {
    const n = crypto.randomBytes(12).toString("hex"), hash = crypto.createHash("sha256").update(hashOf).digest("hex");
    const r = await fetch(BASE + "/api/voice/transcribe", { method: "POST", headers: { "content-type": "audio/wav", "x-voice-mode": mode, "x-pg-v": "1", "x-pg-did": conf.did, "x-pg-ctr": String(c), "x-pg-n": n, "x-pg-s": signWith(`1|${conf.did}|${c}|${n}|voice:${mode}:${hash}`), ...headers }, body: wav });
    return { status: r.status, body: await r.json().catch(() => ({})) };
  };
  const tiny = Buffer.alloc(200, 1), clip = Buffer.alloc(32044, 2);
  await post("override", { mode: "day" });
  let r = await voice(tiny); assert.equal(r.status, 200); assert.deepEqual(r.body, { text: "", quality: "low", seconds: 0 }); ok("a signed voice request in a mode with voice on passes the checks (a clip too short to send on answers 'low')");
  r = await voice(clip); assert.ok([200, 503].includes(r.status)); if (r.status === 503) assert.equal(r.body.error, "unavailable"); ok("a real-sized clip reaches the speech service (no Cloudflare AI here, so 'unavailable' is the expected answer when testing locally)");
  const used = ctr; r = await voice(tiny, "dictation", { c: used }); assert.equal(r.status, 409); ok("a repeated counter is refused as a replay");
  r = await voice(tiny, "dictation", { signWith: (m) => crypto.sign("sha256", Buffer.from(m), { key: other.privateKey, dsaEncoding: "der" }).toString("base64") }); assert.equal(r.status, 403); ok("a signature from another key is refused");
  r = await voice(tiny, "dictation", { hashOf: Buffer.from("different audio") }); assert.equal(r.status, 403); ok("audio that does not match what was signed is refused");
  r = await voice(tiny, "shout"); assert.equal(r.status, 400); ok("an unknown voice mode is refused");
  r = await voice(Buffer.alloc(600_000)); assert.equal(r.status, 413); assert.equal(r.body.error, "too_long"); ok("a recording over the size limit is refused before anything else");
  await post("override", { mode: "school" });
  r = await voice(tiny, "dictation"); assert.equal(r.status, 403); assert.equal(r.body.error, "voice_off"); r = await voice(tiny, "command"); assert.equal(r.body.error, "voice_off"); ok("School/work mode has voice typing and voice commands off by default");
  await post("override", { mode: "day" });
  r = await voice(tiny, "command"); assert.equal(r.status, 200); ok("back in Day mode voice works again");
  let last; for (let i = 0; i < 200; i++) { last = await voice(tiny); if (last.status === 429) break; }
  assert.equal(last.status, 429); assert.equal(last.body.error, "used_up"); ok("a phone is stopped at the daily limit with 'used_up'");
  await post("override", { mode: "auto" }); }

console.log("Navigate");
{ const geo = async (what, body, { c = ++ctr, signWith = sign, did = conf.did } = {}) => {
    const text = typeof body === "string" ? body : JSON.stringify(body), n = crypto.randomBytes(12).toString("hex"), hash = crypto.createHash("sha256").update(text).digest("hex");
    const r = await fetch(BASE + "/api/geo/" + what, { method: "POST", headers: { "content-type": "application/json", "x-pg-v": "1", "x-pg-did": did, "x-pg-ctr": String(c), "x-pg-n": n, "x-pg-s": signWith(`1|${did}|${c}|${n}|geo:${what}:${hash}`) }, body: text });
    return { status: r.status, body: await r.json().catch(() => ({})) };
  };
  await post("override", { mode: "day" });
  let r = await geo("search", { q: "x" }); assert.equal(r.status, 400); ok("a signed place search is accepted by the checks (a one-letter search then answers 'bad request' without calling any outside service)");
  r = await geo("search", { q: "x" }, { c: ctr }); assert.equal(r.status, 409); ok("a repeated counter is refused as a replay");
  r = await geo("route", { from: { lat: 1, lon: 1 }, to: { lat: 2, lon: 2 } }, { signWith: (m) => crypto.sign("sha256", Buffer.from(m), { key: other.privateKey, dsaEncoding: "der" }).toString("base64") }); assert.equal(r.status, 403); ok("a signature from another key is refused");
  r = await geo("search", { q: "x" }, { did: "dnotadevice" }); assert.equal(r.status, 403); ok("an unknown phone is refused");
  r = await geo("route", { from: { lat: 1, lon: 1 }, to: { lat: 2, lon: 2 } }); assert.equal(r.status, 400); ok("places outside Britain are refused");
  r = await geo("search", "x".repeat(3000)); assert.equal(r.status, 413); ok("an oversized request is refused");
  await post("override", { mode: "school" }); r = await geo("search", { q: "x" }); assert.equal(r.status, 403); assert.equal(r.body.error, "where_off"); ok("School/work mode has Navigate off by default and the Worker refuses");
  await post("override", { mode: "day" });
  let last; for (let i = 0; i < 520; i++) { last = await geo("search", { q: "x" }); if (last.status === 429) break; }
  assert.equal(last.status, 429); assert.equal(last.body.error, "used_up"); ok("a phone is stopped at the daily limit with 'used_up'"); await post("override", { mode: "auto" }); }

console.log("Quick check while in use");
{ const ask = async (rev, { signWith = sign, did = conf.did } = {}) => { const n = crypto.randomBytes(12).toString("hex"); const res = await api("POST", "/api/check", { body: { v: 1, did, n, rev, s: signWith(`1|${did}|0|${n}|check:${rev}`) } }); if (res.status === 200) { assert.equal(res.body.n, n); assert.ok(verifyServer(info.serverKey, `1|${res.body.did}|${res.body.n}|${res.body.t}|${res.body.p}`, res.body.s)); res.out = JSON.parse(res.body.p); } return res; };
  const base = JSON.parse((await sync({ battery: 60 })).body.p); assert.ok(Number.isInteger(base.rev)); ok("a sync reply carries the change number");
  let r = await ask(base.rev); assert.equal(r.status, 200); assert.equal(r.out.changed, false); ok("signed check: nothing new; the reply is signed and bound to the question");
  r = await ask(base.rev); assert.equal(r.out.changed, false); ok("the same question again is answered the same: a check uses up no counter");
  await api("GET", `${D}/view`, { parent: true }); assert.equal((await ask(base.rev)).out.changed, false); ok("looking at the parent page is not a change");
  await post("override", { mode: "school" }); r = await ask(base.rev); assert.equal(r.out.changed, true); ok("a parent's change shows at the next check");
  assert.equal((await ask(r.out.rev)).out.changed, false);
  await post("boost", { mode: "day", minutes: 15 }); assert.equal((await ask(r.out.rev)).out.changed, true); ok("so does a boost");
  await post("boost/cancel", {}); const before = (await ask(0)).out.rev; assert.equal((await post("boost", { mode: "nope", minutes: 5 })).status, 400); assert.equal((await ask(before)).out.changed, false); ok("a refused change is not a change");
  await api("POST", "/api/options", { parent: true, body: { history_days: 7 } }); assert.equal((await ask(before)).out.changed, true); ok("so does a family option");
  const view = (await api("GET", `${D}/view`, { parent: true })).body; assert.ok(Date.now() - view.active_at < 60_000); ok("the parent's view knows the phone is in use now");
  assert.equal((await ask(0, { signWith: (m) => crypto.sign("sha256", Buffer.from(m), { key: other.privateKey, dsaEncoding: "der" }).toString("base64") })).status, 403);
  assert.equal((await ask(0, { did: "dnotadevice" })).status, 403); ok("a wrong signature or an unknown phone is refused");
  assert.equal((await sync({ battery: 59 })).status, 200); await post("override", { mode: "auto" }); ok("ordinary check-ins carry on as before"); }

console.log("Release and forget");
assert.equal((await post("release", {})).status, 200);
const rel = JSON.parse((await sync({ battery: 50, cfgVersion: 9999 })).body.p); assert.deepEqual(rel.cmds, [{ type: "release" }]); ok("a release request reaches the phone as a signed release command");
assert.equal((await sync({ battery: 50 })).status, 403); assert.equal((await api("GET", "/api/devices", { parent: true })).body.length, 0); ok("a released phone is forgotten and can no longer check in");

console.log("Versions");
{ const v = await api("GET", "/api/version"); assert.equal(v.status, 200); assert.match(v.body.version, /^\d+\.\d+\.\d+$/); assert.ok(Number.isInteger(v.body.schema) && Number.isInteger(v.body.protocol)); assert.equal(v.body.data_schema, v.body.schema); assert.equal(v.body.storage_version, v.body.version); assert.equal(v.body.needs_newer_code, undefined); ok("/api/version is public and reports the companion version, schema, protocol and the schema of the stored data");
  const o = await api("GET", "/api/options", { parent: true }); assert.deepEqual(o.body.companion, { version: v.body.version, schema: v.body.schema, protocol: v.body.protocol }); ok("the parent's options carry the same companion version, so the page can say 'update available'"); }

console.log(`\n${passed} checks passed`);
