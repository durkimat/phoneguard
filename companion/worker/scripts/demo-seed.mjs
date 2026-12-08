// Demo data for the parent page: three made-up phones (Alex, Sam, Jo) paired and reporting, for trying the page on a LOCAL dev server.
// Run:  npm run dev        (in one terminal; add --persist-to /tmp/pg-demo for a throwaway state)
//       node scripts/demo-seed.mjs      (in another)
// Only http://127.0.0.1 and http://localhost are accepted. Run it once per state: if Alex, Sam or Jo already exist it stops
// (the phones' keys are not kept, so they cannot report again); start again with a fresh state directory.
// Phones are paired and report the way the phone app does (test/protocol.test.mjs): signed with a P-256 key.
import crypto from "node:crypto";

const BASE = process.env.BASE ?? "http://127.0.0.1:8787", ADMIN = process.env.ADMIN ?? "dev-admin-token";
if (!/^http:\/\/(127\.0\.0\.1|localhost)(:\d+)?$/.test(BASE)) { console.error(`Refusing to seed ${BASE}: only a local dev server (http://127.0.0.1 or http://localhost) is accepted.`); process.exit(1); }

// a neutral town centre (not a real address); the phones stand a few hundred metres apart
const CENTRE = [52.41, -1.51];
const AT = { Alex: [CENTRE[0] + 0.003, CENTRE[1]], Sam: [CENTRE[0], CENTRE[1] + 0.006], Jo: [CENTRE[0] - 0.004, CENTRE[1] - 0.001] };
const TODAY = new Date().toISOString().slice(0, 10), YESTERDAY = new Date(Date.now() - 86400_000).toISOString().slice(0, 10);
const APPS = {
  Alex: [["com.android.dialer", "Phone"], ["com.google.android.apps.messaging", "Messages"], ["com.android.camera", "Camera"], ["com.spotify.music", "Spotify"]],
  Sam: [["com.android.dialer", "Phone"], ["com.google.android.apps.messaging", "Messages"], ["com.google.android.apps.maps", "Maps"], ["com.spotify.music", "Spotify"]],
  Jo: [["com.google.android.deskclock", "Clock"], ["com.google.android.apps.messaging", "Messages"]],
};
const PHONES = [
  { name: "Alex", mode: "school", battery: 72, usage: { [TODAY]: { "com.google.android.apps.messaging": 1500, "com.spotify.music": 1260 }, [YESTERDAY]: { "com.android.camera": 900 } } },
  { name: "Sam", mode: "day", battery: 31, usage: { [TODAY]: { "com.google.android.apps.maps": 2400, "com.android.dialer": 300 } }, duolingo: true },
  { name: "Jo", mode: "night", battery: 88, usage: { [TODAY]: { "com.google.android.deskclock": 120 } } },
];

const api = async (method, path, { body, parent = true } = {}) => {
  const r = await fetch(BASE + "/api" + path, { method, headers: { "content-type": "application/json", ...(parent ? { authorization: `Bearer ${ADMIN}` } : {}) }, body: body ? JSON.stringify(body) : undefined });
  const j = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(`${method} ${path}: ${r.status} ${j.error ?? ""}`);
  return j;
};
const pubOf = (kp) => kp.publicKey.export({ type: "spki", format: "der" }).toString("base64");

const existing = (await api("GET", "/devices")).map((d) => d.name);
if (PHONES.some((p) => existing.includes(p.name))) { console.error("Alex, Sam or Jo already exists on this server. Start the dev server with a fresh state directory and run this again."); process.exit(1); }

for (const ph of PHONES) {
  const kp = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" }), encKp = crypto.generateKeyPairSync("ec", { namedCurve: "P-256" });
  const pub = pubOf(kp), e = await api("POST", "/enrol/new");
  const pr = await api("POST", "/pair", { parent: false, body: { token: e.token, pub, encPub: pubOf(encKp), model: "Demo phone", app: "0.6.12", nonce: crypto.randomBytes(12).toString("hex") } });
  const conf = await api("POST", `/pairings/${pr.pairingId}/confirm`, { body: { match: pr.match } });
  const did = conf.did, D = `/devices/${did}`;
  ph.ctr = Math.floor(Date.now() / 1000);
  const sync = (payload) => {
    const n = crypto.randomBytes(12).toString("hex"), p = JSON.stringify(payload), c = ++ph.ctr;
    const s = crypto.sign("sha256", Buffer.from(`1|${did}|${c}|${n}|${p}`), { key: kp.privateKey, dsaEncoding: "der" }).toString("base64");
    return api("POST", "/sync", { parent: false, body: { v: 1, did, ctr: c, n, p, s } });
  };
  const now = Date.now(), fix = (t, [la, lo]) => [t, Number(la.toFixed(6)), Number(lo.toFixed(6)), 25, "gps", ph.mode];
  const state = { battery: ph.battery, version: "0.6.12", mode: ph.mode };
  if (ph.name === "Alex") {   // one phone reports its system and an image app: the Core software table shows them
    state.system = { build: 20261101, securityPatch: "2026-11-01", device: "demo", vendor: "demo", status: null };
    state.imageApps = [{ pkg: "com.android.webview", c: 500, v: "120.0", s: "a".repeat(64) }];
    // the overnight updater's list: the apps the store installed (Spotify here), so they get the store note and the overnight switch
    state.updates = { at: Date.now() - 3_600_000, why: "no Wi-Fi", lastWifi: Date.now() - 3_600_000, apps: [{ pkg: "com.spotify.music", name: "Spotify", version: "8.9.0" }], results: [] };
  }
  // the first report sets the app list as known; a later new app is what shows as waiting for a decision
  await sync({ state, apps: APPS[ph.name].map(([pkg, label]) => ({ pkg, label })), labels: Object.fromEntries(APPS[ph.name]), usage: ph.usage, loc: [fix(now - 600_000, AT[ph.name])] });
  await api("POST", `${D}/rename`, { body: { name: ph.name } });
  if (ph.mode !== "day") await api("POST", `${D}/override`, { body: { mode: ph.mode } });
  if (ph.duolingo) await sync({ state: { battery: ph.battery, version: "0.6.12", mode: ph.mode }, apps: [...APPS[ph.name], ["com.duolingo", "Duolingo"]].map(([pkg, label]) => ({ pkg, label })), labels: Object.fromEntries([...APPS[ph.name], ["com.duolingo", "Duolingo"]]), usage: ph.usage, loc: [fix(now - 60_000, AT[ph.name])] });
  else await sync({ state, apps: APPS[ph.name].map(([pkg, label]) => ({ pkg, label })), labels: Object.fromEntries(APPS[ph.name]), usage: ph.usage, loc: [fix(now, AT[ph.name])] });
  console.log(`paired and reporting: ${ph.name} (${ph.mode} mode, battery ${ph.battery}%)`);
}
console.log(`Done. Open ${BASE}/#k=${ADMIN}`);
