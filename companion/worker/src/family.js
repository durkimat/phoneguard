// One Durable Object per family: holds the server keys, the pairings, the devices and their config.
// All state is in SQLite inside the object, so the family's data lives only in the parent's own Cloudflare account.
import { DurableObject } from "cloudflare:workers";
import * as S from "./hub/schedule.js";
import * as H from "./hub/hub.js";
import * as LW from "./hub/location-watch.js";
import * as BD from "./hub/badge.js";
import * as FW from "./hub/follow.js";
import * as WK from "./hub/wake.js";
import * as UL from "./hub/unlock.js";
import * as CS from "./hub/cosmic.js";
import * as PW from "./hub/power.js";
import * as LT from "./hub/location-tries.js";
import * as BK from "./hub/backup.js";
import { seal } from "./seal.js";
import { cleanSystemUpdate, reportedSystem } from "./hub/system-update.js";
import { softwareView } from "./hub/software.js";
import { phoneStatus } from "./page/phone-model.js";
import { packState, readState } from "./hub/phone-state.js";
import { parseRelease, parseReleaseJson, parseSha256Text, parseCompanionInfo } from "./hub/store.js";
import { migrate } from "./migrations.js";
import { DAILY_CAP, MODES as VOICE_MODES } from "./voice.js";
import { GEO_CAP, TILE_CAP, WHAT as GEO_WHAT } from "./geo.js";
import { passkeyRoute } from "./passkey-routes.js";
import { listKeys, createKey, removeKey, keyFor, touchKey } from "./ha-keys.js";
import { COMPANION_VERSION, SCHEMA, PROTOCOL } from "./version.js";
import { b64, unb64, importPub, importPriv, newServerKeys, signDer, verifyDer, sha256, hex, matchNumber, randomCode } from "./crypto.js";

const V = 1;
const TOKEN_TTL_MS = 10 * 60 * 1000;
const MAX_PAIR_TRIES = 3;
const HA_WINDOW_MS = 10 * 60 * 1000, HA_MAX_REQUESTS = 120, HA_TOUCH_MS = 10 * 60 * 1000;   // per Home Assistant key: 120 requests in 10 minutes; last_used is written at most every 10 minutes
const json = (o, status = 200) => Response.json(o, { status });
// The newest system image: the newest published release tagged image-... that has system-update.json. A failed fetch keeps what was known before; a list with no such release drops it.
async function systemImage(head, known) {
  let list; try { const r = await fetch("https://api.github.com/repos/durkimat/phoneguard/releases?per_page=30", { headers: { accept: "application/vnd.github+json", ...head } }); if (!r.ok) return known; list = await r.json(); } catch { return known; }
  if (!Array.isArray(list)) return known;
  const asset = (x) => (Array.isArray(x?.assets) ? x.assets.find((a) => a?.name === "system-update.json") : null);
  const found = list.filter((x) => x && !x.draft && !x.prerelease && String(x.tag_name ?? "").startsWith("image-") && asset(x))
    .sort((a, b) => String(b.published_at ?? "").localeCompare(String(a.published_at ?? "")))[0];
  if (!found) return null;
  const url = asset(found).browser_download_url; if (typeof url !== "string" || !url.startsWith("https://")) return known;
  try { const f = await fetch(url, { headers: head }); if (!f.ok) return known; return cleanSystemUpdate(await f.json()); } catch { return known; }
}

export class Family extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.haHits = new Map();   // key id -> times of its recent requests (in memory: a restart only resets the count)
    const run = () => migrate(this.sql);
    this.db = ctx.storage.transactionSync ? ctx.storage.transactionSync(run) : run();
  }

  // ---- the guarded phone's settings (child), what it reported (rt) and the family options ----------------------------------------

  options() { const r = this.sql.exec("SELECT v FROM meta WHERE k='options'").toArray()[0]; return r ? JSON.parse(r.v) : {}; }
  setOptions(o) { this.sql.exec("INSERT OR REPLACE INTO meta VALUES ('options', ?)", JSON.stringify(o)); }
  latest() { const r = this.sql.exec("SELECT v FROM meta WHERE k='latest'").toArray()[0]; return r ? JSON.parse(r.v) : null; }
  /** Days of location history to keep (0 switches the history off; the newest position is still shown). */
  historyDays() { const d = this.options().history_days; return Number.isInteger(d) ? d : 7; }
  storeFixes(did, loc, now) {
    const days = this.historyDays(); if (days <= 0) return;
    for (const f of H.validFixes(loc)) if (f[0] >= now - days * 86400_000) this.sql.exec("INSERT OR IGNORE INTO fixes VALUES (?,?,?,?,?,?,?)", did, ...f);
    this.sql.exec("DELETE FROM fixes WHERE did=? AND t < ?", did, now - days * 86400_000);
  }
  /** A phone's picture and colour; a colour is given by the order the phones joined until the parent chooses one. */
  badge(did) {
    const r = this.sql.exec("SELECT v FROM meta WHERE k=?", "badge:" + did).toArray()[0], own = r ? JSON.parse(r.v) : {};
    const order = this.sql.exec("SELECT did FROM devices ORDER BY created, did").toArray().findIndex((x) => x.did === did);
    return { colour: BD.defaultColour(Math.max(0, order)), ...own };
  }
  setBadge(did, change) {
    const r = this.sql.exec("SELECT v FROM meta WHERE k=?", "badge:" + did).toArray()[0];
    this.sql.exec("INSERT OR REPLACE INTO meta VALUES (?, ?)", "badge:" + did, JSON.stringify(BD.clean(r ? JSON.parse(r.v) : {}, change)));
  }
  dropBadge(did) { this.sql.exec("DELETE FROM meta WHERE k=?", "badge:" + did); }

  /** "Track now" for a phone (hub/follow.js): kept apart from its settings and history, so its frequent updates write very little. */
  follow(did) { const r = this.sql.exec("SELECT v FROM meta WHERE k=?", "follow:" + did).toArray()[0]; return r ? JSON.parse(r.v) : null; }
  setFollow(did, f) { this.sql.exec("INSERT OR REPLACE INTO meta VALUES (?, ?)", "follow:" + did, JSON.stringify(f)); }
  dropExtras(did) { this.dropBadge(did); this.sql.exec("DELETE FROM meta WHERE k=?", "follow:" + did); }

  load(did) { const r = this.sql.exec("SELECT child, rt FROM hub WHERE did=?", did).toArray()[0]; return r ? { ch: JSON.parse(r.child), rt: JSON.parse(r.rt) } : null; }
  save(did, h) { this.sql.exec("INSERT OR REPLACE INTO hub VALUES (?,?,?)", did, JSON.stringify(h.ch), JSON.stringify(h.rt)); }

  /** Builds the phone's config from the settings; a new version number is stored only when something changed (the window moves on each day, so this also runs at every check-in). */
  refreshConfig(did, h, now = Date.now()) {
    const cfg = S.buildConfig(h.ch, now, this.options()), hash = S.cfgHash(cfg);
    const row = this.sql.exec("SELECT version, body, hash FROM config WHERE did=?", did).toArray()[0];
    if (row && row.hash === hash) return { version: row.version, hash, cfg: JSON.parse(row.body) };
    const version = (row?.version ?? 0) + 1, body = { ...cfg, version };
    this.sql.exec("INSERT OR REPLACE INTO config (did, version, body, hash) VALUES (?,?,?,?)", did, version, JSON.stringify(body), hash);
    return { version, hash, cfg: body };
  }

  async keys() {
    let r = this.sql.exec("SELECT v FROM meta WHERE k='keys'").toArray()[0];
    if (!r) { const k = await newServerKeys(); this.sql.exec("INSERT INTO meta VALUES ('keys', ?)", JSON.stringify(k)); return { ...k, privKey: await importPriv(k.priv) }; }
    const k = JSON.parse(r.v); return { ...k, privKey: await importPriv(k.priv) };
  }

  /** Signed reply envelope: {v, did, n, t, p, s}; s signs `v|did|n|t|p` (nonce echoed so replays and forged servers fail). */
  async reply(did, nonce, payload) {
    const { privKey } = await this.keys();
    const t = Date.now(), p = JSON.stringify(payload);
    return { v: V, did, n: nonce, t, p, s: await signDer(privKey, `${V}|${did}|${nonce}|${t}|${p}`) };
  }

  /** A signed phone call that is not a sync: checks the device, the signature over `v|did|ctr|n|<text>` and the counter, and uses the counter up. Returns {d} or {res}. */
  async signedBy(body, text) {
    const { v, did, ctr, n, s } = body;
    const d = this.sql.exec("SELECT * FROM devices WHERE did=?", did ?? "").toArray()[0];
    if (!d || v !== V || !Number.isInteger(ctr) || typeof n !== "string" || typeof s !== "string") return { res: json({ error: "rejected" }, 403) };
    if (!(await verifyDer(await importPub(d.pub), s, `${v}|${did}|${ctr}|${n}|${text}`))) return { res: json({ error: "bad signature" }, 403) };
    if (ctr <= d.ctr) return { res: json({ error: "replay" }, 409) };
    this.sql.exec("UPDATE devices SET ctr=? WHERE did=?", ctr, did);
    return { d };
  }

  /** The settings of the mode a phone is in right now (the timetable, an override or a boost decides which). */
  modeNow(did, d, now) {
    const h = this.load(did) ?? { ch: S.defaultChild(d.model || "Phone"), rt: H.newRuntime() };
    const cfg = this.refreshConfig(did, h, now).cfg;
    return cfg.modes[S.resolveMode(cfg, H.activeBoost(h.rt, now), now)] ?? {};
  }

  /** Counts one use of a daily-limited feature for a phone (the day changes at 00:00 UTC, like Cloudflare's free allowance). False when the limit is reached. */
  bump(kind, did, cap, now) {
    const day = new Date(now).toISOString().slice(0, 10), key = `${kind}:${did}:${day}`;
    this.sql.exec("DELETE FROM meta WHERE k LIKE ? AND k NOT LIKE ?", `${kind}:%`, `${kind}:%:${day}`);
    const used = Number(this.sql.exec("SELECT v FROM meta WHERE k=?", key).toArray()[0]?.v ?? 0);
    if (used >= cap) return false;
    this.sql.exec("INSERT OR REPLACE INTO meta VALUES (?, ?)", key, String(used + 1));
    return true;
  }

  /** How much of each daily allowance a phone has used today (UTC day), for the parent page. */
  quota(did, now) {
    const day = new Date(now).toISOString().slice(0, 10), used = (k) => Number(this.sql.exec("SELECT v FROM meta WHERE k=?", `${k}:${did}:${day}`).toArray()[0]?.v ?? 0);
    return { voice: { used: used("voice"), cap: DAILY_CAP }, geo: { used: used("geo"), cap: GEO_CAP }, tile: { used: used("tile"), cap: TILE_CAP }, resets: "00:00 UTC" };
  }

  /** A number that goes up with every change a parent makes, so a phone in use can ask "anything new?" without a full check-in. */
  rev() { return Number(this.sql.exec("SELECT v FROM meta WHERE k='rev'").toArray()[0]?.v ?? 0); }
  bumpRev() { this.sql.exec("INSERT OR REPLACE INTO meta VALUES ('rev', ?)", String(this.rev() + 1)); }

  /** Home Assistant (/ha/v1, reached through /api/ha/v1). The front door has checked the key's prefix; the key itself is checked here. Nothing is
   *  written except last_used, and a mode change goes through the same route the parent page uses, so the phone hears of it at once. */
  async haApi(req, url) {
    if (this.db.tooNew) return json({ error: "This family's data is newer than this Worker's code. Update the companion with the setup tool." }, 503);
    const now = Date.now(), route = url.pathname.slice("/ha/v1".length), m = req.method;
    const key = await keyFor(this.sql, req.headers.get("x-pg-ha-key") ?? "");
    if (!key) return json({ error: "this key is unknown or was removed" }, 401);
    if (!this.haAllowed(key.id, now)) return json({ error: "too many requests for this key: at most 120 in 10 minutes" }, 429);
    if (key.last_used == null || now - key.last_used >= HA_TOUCH_MS) touchKey(this.sql, key.id, now);
    if (route === "/state" && m === "GET") return json(this.haState(now));
    const mm = route.match(/^\/phones\/([a-z0-9]+)\/mode$/);
    if (mm && m === "POST") {
      if (key.scope !== "control") return json({ error: "this key can only read; a key that can switch modes is needed" }, 403);
      const did = mm[1];
      if (!this.sql.exec("SELECT did FROM devices WHERE did=?", did).toArray()[0]) return json({ error: "unknown phone" }, 404);
      let body = null; try { body = JSON.parse(await req.text()); } catch { /* refused below */ }
      if (!body || typeof body !== "object" || Array.isArray(body) || !("mode" in body) || !(body.mode === null || typeof body.mode === "string"))
        return json({ error: 'send {"mode": "<mode id>"}, or {"mode": null} to follow the timetable again' }, 400);
      if (body.mode !== null && !Object.keys(this.load(did)?.ch.modes ?? {}).includes(body.mode)) return json({ error: "this phone has no mode with that id" }, 400);
      const res = await this.fetch(new Request(`https://family/devices/${did}/override`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ mode: body.mode }) }));
      return res.ok ? json({ ok: true }) : res;
    }
    // Ring the phone: {} asks for one ring (a ring already waiting is not doubled). Message: {"message": text, "title"?: sender}; at most five wait.
    const am = route.match(/^\/phones\/([a-z0-9]+)\/(ring|message)$/);
    if (am && m === "POST") {
      if (key.scope !== "control") return json({ error: "this key can only read; a key that can change things is needed" }, 403);
      const did = am[1];
      if (!this.sql.exec("SELECT did FROM devices WHERE did=?", did).toArray()[0]) return json({ error: "unknown phone" }, 404);
      let body = null; try { body = JSON.parse(await req.text()); } catch { /* refused below */ }
      if (!body || typeof body !== "object" || Array.isArray(body)) return json({ error: am[2] === "ring" ? "send {} to ring the phone" : 'send {"message": "text", "title": "optional sender"}' }, 400);
      let res;
      if (am[2] === "ring") res = await this.fetch(new Request(`https://family/devices/${did}/ring`, { method: "POST", headers: { "content-type": "application/json" }, body: "{}" }));
      else {
        if (typeof body.message !== "string" || (body.title != null && typeof body.title !== "string"))
          return json({ error: 'send {"message": "text", "title": "optional sender"}; the message is text, the title is text too' }, 400);
        res = await this.fetch(new Request(`https://family/devices/${did}/message`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ text: body.message, from: body.title ?? "" }) }));
      }
      return res.ok ? json({ ok: true }) : res;
    }
    // Track now: {"minutes": 1..60} starts it (nothing to do if one is already under way), {"minutes": 0} stops it. The same as the parent page's button.
    const tm = route.match(/^\/phones\/([a-z0-9]+)\/track$/);
    if (tm && m === "POST") {
      if (key.scope !== "control") return json({ error: "this key can only read; a key that can change things is needed" }, 403);
      const did = tm[1];
      if (!this.sql.exec("SELECT did FROM devices WHERE did=?", did).toArray()[0]) return json({ error: "unknown phone" }, 404);
      let body = null; try { body = JSON.parse(await req.text()); } catch { /* refused below */ }
      const mins = body?.minutes;
      if (!Number.isInteger(mins) || mins < 0 || mins > 60) return json({ error: 'send {"minutes": 1 to 60} to start tracking, or {"minutes": 0} to stop' }, 400);
      const under = ["waiting", "tracking"].includes(FW.status(this.follow(did), now).state);
      if ((mins === 0) !== under) return json({ ok: true });   // nothing to stop, or already running
      const res = await this.fetch(new Request(`https://family/devices/${did}/${mins ? "follow" : "follow/stop"}`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(mins ? { minutes: mins } : {}) }));
      return res.ok ? json({ ok: true }) : res;
    }
    return json({ error: "not found" }, 404);
  }
  /** At most HA_MAX_REQUESTS for a key in any HA_WINDOW_MS. A refused request is not counted, so waiting clears it. */
  haAllowed(id, now) {
    const hits = (this.haHits.get(id) ?? []).filter((t) => now - t < HA_WINDOW_MS), ok = hits.length < HA_MAX_REQUESTS;
    if (ok) hits.push(now);
    this.haHits.set(id, hits);
    return ok;
  }
  /** The only things Home Assistant is told about a phone. Read only: the mode is worked out from the settings without saving them. */
  haState(now) {
    const rows = this.sql.exec("SELECT did, model, app, last_seen, state FROM devices ORDER BY created, did").toArray();
    return {
      version: 1, companion: COMPANION_VERSION,
      phones: rows.map((r) => {
        const h = this.load(r.did) ?? { ch: S.defaultChild(r.model || "Phone"), rt: H.newRuntime() };
        const cfg = S.buildConfig(h.ch, now, this.options()), boost = H.activeBoost(h.rt, now), mode = S.resolveMode(cfg, boost, now);
        const run = this.follow(r.did); FW.overlay(h.rt, run);   // positions found while tracking count too (this copy is not saved)
        const battery = readState(r.state).battery, fix = h.rt.fix, track = FW.status(run, now);
        // read only: the software rows and the phone's own report are worked out, nothing is saved
        const ps = phoneStatus(h.rt.state), sys = reportedSystem(h.rt.state), rows = softwareView(h.rt, this.latest(), h.ch.commands ?? [], h.ch.app_log ?? [], this.options()).rows;
        const waiting = (key) => { const x = rows.find((y) => y.key === key); return x ? !["current", "restart"].includes(x.state) : null; };
        return {
          id: r.did, name: String(h.ch.name || r.model || "Phone"), model: String(r.model ?? ""), app: String(readState(r.state).version || r.app || "") || null, last_seen: r.last_seen ?? null,
          battery: Number.isInteger(battery) ? battery : null,
          charging: ps.charging, plug: ps.plug, network: ps.net, next_alarm: ps.alarm, ringer: ps.ringer,
          screen_time_today_min: H.screenToday(h.rt.usage, h.ch.tz, now),
          security_patch: sys?.securityPatch || null,
          system_update_available: waiting("system"), app_update_available: waiting("app"),
          mode, mode_name: String(cfg.modes[mode]?.name ?? mode),
          modes: Object.entries(cfg.modes).map(([id, x]) => ({ id, name: String(x.name ?? id) })),
          override: cfg.override ?? null,
          boost: boost ? { mode: boost.mode, until: boost.until } : null,
          tracking: ["waiting", "tracking", "stopping"].includes(track.state) ? { state: track.state, until: track.until ?? null } : null,
          location: Array.isArray(fix) ? { lat: fix[1], lon: fix[2], accuracy: Number.isFinite(fix[3]) ? Math.round(fix[3]) : null, at: fix[0] } : null,
        };
      }),
    };
  }

  // ---- waking a phone by text (docs/wake-by-text.md) ----------------------------------------------------------------------------

  /** The parent's Cosmic SMS account: {user, pass, sender}. Never sent back to a page. */
  smsAccount() { const r = this.sql.exec("SELECT v FROM meta WHERE k='sms'").toArray()[0]; return r ? JSON.parse(r.v) : null; }
  smsView() { const a = this.smsAccount(); return a ? { set: true, user: a.user, sender: a.sender } : { set: false }; }
  /** Texts a phone awake when something waits for it and its next check-in is more than two minutes off. force: send now whatever the rule says (the parent's test). */
  async maybeWake(did, force = false) {
    const h = this.load(did); if (!h) return { sent: false, why: "unknown phone" };
    const w = h.ch.wake ?? {}, now = Date.now(), cfg = this.refreshConfig(did, h, now).cfg, md = cfg.modes[S.resolveMode(cfg, H.activeBoost(h.rt, now), now)] ?? {};
    const base = { now, lastSeen: h.rt.last_seen, cycleMin: Number(md.syncEvery) || 15, grid: Number.isFinite(md.syncEvery), sent: w.sent ?? [] };
    const minutes = Math.max(1, Math.round((WK.nextCheckIn(base) - now) / 60_000)), account = this.smsAccount();
    const auto = Boolean(w.on && w.number && w.key && account);
    if (force) { if (!w.key || !w.number) return { sent: false, why: "add the phone's number first" }; if (!account) return { sent: false, why: "no text service is set up" }; }
    else {
      // The phone must hold its key (it gets one at its first check-in) and say it can be woken by text; then: is waking worth it now?
      if (!w.key || h.rt.state?.wake !== true) return { sent: false, why: "the phone cannot be woken by text yet" };
      const worth = WK.decide({ ...base, on: true, number: "x", sent: auto ? base.sent : [] });
      if (!worth.send) return { sent: false, why: worth.why };
      if (!auto) return { sent: false, offer: true, minutes, why: account ? "off for this phone" : "no text service is set up" };   // the parent's own phone can send it
    }
    const record = (change) => { const g = this.load(did); if (g?.ch.wake) { Object.assign(g.ch.wake, change); this.save(did, g); } };
    const ctr = (w.ctr ?? 0) + 1, r = await CS.send(account, w.number, await WK.messageFor(w.key, ctr));
    const g = this.load(did); const cur = g?.ch.wake ?? w;
    record({ ctr: Math.max(ctr, cur.ctr ?? 0), sent: [...(cur.sent ?? []).filter((t) => now - t < 3_600_000), now], last: { at: now, ok: r.ok, detail: r.detail } });
    return r.ok ? { sent: true, why: "" } : { sent: false, offer: !force, minutes, why: r.detail };
  }

  // ---- backups ---------------------------------------------------------------------------------------------------------------------

  backupKey() { const r = this.sql.exec("SELECT v FROM meta WHERE k='backupkey'").toArray()[0]; return r ? JSON.parse(r.v) : null; }
  /** The family's backup key pair, made the first time backup is turned on. Both halves stay here, behind the parent's sign-in. */
  async ensureBackupKey() {
    let key = this.backupKey();
    if (!key) {
      const kp = await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, true, ["deriveBits"]);
      const made = { pub: b64(await crypto.subtle.exportKey("spki", kp.publicKey)), priv: b64(await crypto.subtle.exportKey("pkcs8", kp.privateKey)) };
      if (!(key = this.backupKey())) { key = made; this.sql.exec("INSERT OR REPLACE INTO meta VALUES ('backupkey', ?)", JSON.stringify(key)); }
    }
    if (this.options().backup_pub !== key.pub) this.setOptions({ ...this.options(), backup_pub: key.pub });
  }
  dropBackups(ids) { for (const id of ids) { this.sql.exec("DELETE FROM backups WHERE id=?", id); this.sql.exec("DELETE FROM backup_data WHERE id=?", id); } }

  /** A phone's upload. The signature covers the bytes and the two headers that go with them. */
  async storeBackup(req) {
    const q = req.headers, head = q.get("x-backup-head") ?? "", info = q.get("x-backup-info") ?? "";
    if (head.length > 600 || info.length > 300) return json({ error: "rejected" }, 400);
    const bytes = new Uint8Array(await req.arrayBuffer());
    if (bytes.length === 0 || bytes.length > BK.MAX_BYTES) return json({ error: "too_long" }, 413);
    const hash = hex(new Uint8Array(await crypto.subtle.digest("SHA-256", bytes))), extra = hex(await sha256(`${head}\n${info}`));
    const a = await this.signedBy({ v: Number(q.get("x-pg-v")), did: q.get("x-pg-did") ?? "", ctr: Number(q.get("x-pg-ctr")), n: q.get("x-pg-n") ?? "", s: q.get("x-pg-s") ?? "" }, `backup:${extra}:${hash}`);
    if (a.res) return a.res;
    const d = a.d, now = Date.now(), h = this.load(d.did);
    if (!h?.ch.backup || !this.backupKey()) return json({ error: "backup_off" }, 403);
    let cleanHead, cleanInfo; try { cleanHead = BK.cleanHead(JSON.parse(head)); cleanInfo = BK.cleanInfo(JSON.parse(info)); } catch { return json({ error: "not a backup" }, 400); }
    if (!this.bump("backup", d.did, BK.PER_DAY, now)) return json({ error: "used_up" }, 429);
    const id = "b" + randomCode(12).toLowerCase();
    this.sql.exec("INSERT INTO backups VALUES (?,?,?,?,?,?,?)", id, d.did, h.ch.name ?? d.model, now, bytes.length, JSON.stringify(cleanHead), JSON.stringify(cleanInfo));
    for (let i = 0, seq = 0; i < bytes.length; i += BK.CHUNK, seq++) this.sql.exec("INSERT INTO backup_data VALUES (?,?,?)", id, seq, bytes.slice(i, i + BK.CHUNK));
    this.dropBackups(BK.toDrop(this.sql.exec("SELECT id, t FROM backups WHERE did=?", d.did).toArray(), now));
    return json({ ok: true, id });
  }

  /** A phone fetching a backup: only the one its parent has just asked it to restore. */
  async sendBackup(body) {
    const a = await this.signedBy(body, `restore:${body.id}`); if (a.res) return a.res;
    if (this.load(a.d.did)?.ch.restore?.id !== body.id) return json({ error: "not asked for" }, 403);
    const row = this.sql.exec("SELECT did, head FROM backups WHERE id=?", body.id).toArray()[0];
    if (!row) return json({ error: "no such backup" }, 404);
    const parts = this.sql.exec("SELECT data FROM backup_data WHERE id=? ORDER BY seq", body.id).toArray().map((r) => new Uint8Array(r.data));
    const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0)); let at = 0; for (const p of parts) { out.set(p, at); at += p.length; }
    return new Response(out, { headers: { "content-type": "application/octet-stream", "x-backup-head": row.head, "x-backup-did": row.did } });
  }

  async fetch(req) {
    const url = new URL(req.url);
    if (url.pathname.startsWith("/ha/")) return this.haApi(req, url);
    const parentChange = req.method === "POST" && (url.pathname === "/options" || url.pathname.startsWith("/devices/"));
    const res = await this.handle(req);
    if (parentChange && res.ok) {
      this.bumpRev();   // any of them: simpler than listing which ones reach the phone, and never misses one
      const w = /^\/devices\/([a-z0-9]+)\/(ring|message|follow)$/.exec(url.pathname);
      if (w) {   // something now waits for the phone: text it awake if its next check-in is far off; if that cannot be done here, say so, and the page offers the parent's own phone
        const wake = await this.maybeWake(w[1]).catch(() => null);
        if (wake) return json({ ...(await res.json().catch(() => ({}))), wake }, res.status);
      }
    }
    return res;
  }

  async handle(req) {
    const url = new URL(req.url), path = url.pathname, m = req.method;
    if (path === "/version") { const r = this.sql.exec("SELECT v FROM meta WHERE k='schema'").toArray()[0]; return json({ data_schema: r ? Number(r.v) : 0, code_version: COMPANION_VERSION, needs_newer_code: Boolean(this.db.tooNew) }); }   // answers even when the code is too old for the data
    if (this.db.tooNew) return json({ error: `This family's data is newer (schema ${this.db.stored}) than this Worker's code (schema ${SCHEMA}). Update the companion with the setup tool; nothing was changed.` }, 503);
    if (path === "/phone/backup" && m === "POST") return this.storeBackup(req);   // the body is the backup itself, not JSON
    const body = m === "POST" ? await req.json().catch(() => ({})) : {};
    if (path === "/phone/restore" && m === "POST") return this.sendBackup(body);
    if (path === "/info") return json({ v: V, serverKey: (await this.keys()).pub });
    const pk = await passkeyRoute({ sql: this.sql, path, method: m, body, origin: req.headers.get("x-pg-origin") ?? "", bearer: req.headers.get("x-pg-bearer") ?? "", now: Date.now() });
    if (pk) return pk;

    // parent: Home Assistant access keys (the Settings card). Only a hash of each key is kept; the key comes back once, from the POST.
    if (path === "/tokens" && m === "GET") return json(listKeys(this.sql));
    if (path === "/tokens" && m === "POST") { try { return json(await createKey(this.sql, body, Date.now())); } catch (e) { return json({ error: e.message }, 400); } }
    if (path === "/tokens/remove" && m === "POST") return removeKey(this.sql, body?.id) ? json({ ok: true }) : json({ error: "no such key" }, 404);

    // parent: create a one-time enrolment token (the QR / typed code)
    if (path === "/enrol/new" && m === "POST") {
      const token = randomCode(10), expires = Date.now() + TOKEN_TTL_MS;
      this.sql.exec("INSERT INTO tokens (hash, expires) VALUES (?, ?)", hex(await sha256(token)), expires);
      return json({ token, expires, serverKey: (await this.keys()).pub });
    }

    // phone: asks to pair. The token is single-use and limited to a few tries.
    if (path === "/pair" && m === "POST") {
      const { token, pub, encPub = body.pub, model = "", app = "", nonce } = body;
      if (typeof token !== "string" || typeof pub !== "string" || typeof nonce !== "string") return json({ error: "bad request" }, 400);
      const th = hex(await sha256(token.toUpperCase().replace(/[^A-Z0-9]/g, "")));
      const t = this.sql.exec("SELECT expires, tries, used FROM tokens WHERE hash=?", th).toArray()[0];
      if (!t || t.used || t.expires < Date.now()) return json({ error: "token invalid or expired" }, 403);
      if (t.tries >= MAX_PAIR_TRIES) return json({ error: "too many tries" }, 429);
      this.sql.exec("UPDATE tokens SET tries = tries + 1 WHERE hash=?", th);
      try { await importPub(pub); await crypto.subtle.importKey("spki", unb64(encPub), { name: "ECDH", namedCurve: "P-256" }, false, []); } catch { return json({ error: "bad public key" }, 400); }
      const id = randomCode(12), match = await matchNumber(token.toUpperCase().replace(/[^A-Z0-9]/g, ""), pub);
      this.sql.exec("INSERT INTO pairings VALUES (?,?,?,?,?,?,?,?,?,?,NULL)", id, th, pub, encPub, model.slice(0, 60), app.slice(0, 20), nonce.slice(0, 64), match, Date.now(), "pending");
      return json({ pairingId: id, match });
    }

    // phone: polls for the parent's confirmation
    if (path.startsWith("/pair/") && m === "GET") {
      const id = path.slice(6);
      const r = this.sql.exec("SELECT status, did, nonce FROM pairings WHERE id=?", id).toArray()[0];
      if (!r) return json({ error: "unknown" }, 404);
      if (r.status !== "confirmed") return json({ status: r.status });
      const dev = this.sql.exec("SELECT recovery_hash FROM devices WHERE did=?", r.did).toArray()[0];
      const cfg = this.sql.exec("SELECT version, body FROM config WHERE did=?", r.did).toArray()[0];
      return json({ status: "confirmed", reply: await this.reply(r.did, r.nonce, { did: r.did, recoveryHash: dev.recovery_hash, configVersion: cfg.version, config: JSON.parse(cfg.body) }) });
    }

    // parent: list pending pairings and confirm one (the 4-digit numbers must match on both screens)
    if (path === "/pairings" && m === "GET") {
      return json(this.sql.exec("SELECT id, model, app, match, created FROM pairings WHERE status='pending' ORDER BY created DESC").toArray());
    }
    if (path.startsWith("/pairings/") && path.endsWith("/confirm") && m === "POST") {
      const id = path.split("/")[2];
      const r = this.sql.exec("SELECT * FROM pairings WHERE id=?", id).toArray()[0];
      if (!r || r.status !== "pending") return json({ error: "no such pending pairing" }, 404);
      if (body.match !== r.match) return json({ error: "numbers do not match" }, 409);
      const did = "d" + randomCode(10).toLowerCase(), recoveryKey = randomCode(24).match(/.{4}/g).join("-");
      this.sql.exec("INSERT INTO devices (did, pub, enc_pub, model, app, ctr, last_seen, state, recovery_hash, created) VALUES (?,?,?,?,?,0,NULL,'{}',?,?)", did, r.pub, r.enc_pub, r.model, r.app, hex(await sha256(recoveryKey)), Date.now());
      const child = S.defaultChild((r.model || "Phone").slice(0, 60)); child.person = child.name;
      const h = { ch: child, rt: H.newRuntime() }; if (this.options().app_store_auto !== false) { try { H.queueStore(h.ch, h.rt, Date.now()); } catch { /* nothing to do */ } }   // the app store goes onto every new phone unless the parent switched that off
      this.save(did, h); this.refreshConfig(did, h);
      this.sql.exec("UPDATE pairings SET status='confirmed', did=? WHERE id=?", did, id);
      this.sql.exec("UPDATE tokens SET used=1 WHERE hash=?", r.token);
      return json({ did, recoveryKey }); // shown once to the parent; only its hash is kept
    }

    // phone: "anything new?" {v, did, n, rev, s}, s over v|did|0|n|check:<rev>. Asked about once a minute while the phone is in use, so it writes
    // nothing: no counter is used up (a replayed question only learns whether something changed, and the answer is bound to the question's nonce).
    if (path === "/check" && m === "POST") {
      const { v, did, n, rev, s } = body;
      const d = this.sql.exec("SELECT pub FROM devices WHERE did=?", did ?? "").toArray()[0];
      if (!d || v !== V || !Number.isInteger(rev) || typeof n !== "string" || n.length > 64 || typeof s !== "string") return json({ error: "rejected" }, 403);
      if (!(await verifyDer(await importPub(d.pub), s, `${v}|${did}|0|${n}|check:${rev}`))) return json({ error: "bad signature" }, 403);
      (this.activeAt ??= new Map()).set(did, Date.now());   // in memory only: forgotten when the object sleeps, which is fine for "in use now"
      const now = this.rev();
      return json(await this.reply(did, n, { rev: now, changed: rev !== now }));
    }

    // phone: the frequent, small update while it is being tracked: {v, did, ctr, n, p, s}, s over v|did|ctr|n|follow:p. p is
    // { follow: {id, state, left, ran}, loc, locTry, battery }. The answer says whether to go on, for how long, or to stop.
    if (path === "/follow" && m === "POST") {
      const { n, p } = body;
      if (typeof p !== "string" || p.length > 60_000) return json({ error: "rejected" }, 403);
      const a = await this.signedBy(body, `follow:${p}`); if (a.res) return a.res; const d = a.d;
      let sent; try { sent = JSON.parse(p); } catch { return json({ error: "bad payload" }, 400); }
      if (!sent || typeof sent !== "object") return json({ error: "bad payload" }, 400);
      const now = Date.now(), state = readState(d.state);
      if (typeof sent.battery === "number") state.battery = sent.battery;
      this.sql.exec("UPDATE devices SET last_seen=?, state=? WHERE did=?", now, packState(state), d.did);
      this.storeFixes(d.did, sent.loc, now);
      let following = this.follow(d.did);
      if (following) { following = FW.receive(following, sent, now); this.setFollow(d.did, following); }
      return json(await this.reply(d.did, n, { follow: FW.forPhone(following, now), rev: this.rev() }));
    }

    // phone: signed sync {v, did, ctr, n, p, s}: counter must increase, signature must verify.
    // The payload is either the older lean state ({cfgVersion, mode, battery, ...}) or the full Home Assistant style report ({state, apps, usage, power, reaped, appResults, loc, labels, cfgh}).
    if (path === "/sync" && m === "POST") {
      const { v, did, ctr, n, p, s } = body;
      const d = this.sql.exec("SELECT * FROM devices WHERE did=?", did ?? "").toArray()[0];
      if (!d || v !== V || !Number.isInteger(ctr) || typeof n !== "string" || typeof p !== "string") return json({ error: "rejected" }, 403);
      if (!(await verifyDer(await importPub(d.pub), s, `${v}|${did}|${ctr}|${n}|${p}`))) return json({ error: "bad signature" }, 403);
      if (ctr <= d.ctr) return json({ error: "replay" }, 409);
      let payload = {}; try { payload = JSON.parse(p); } catch { return json({ error: "bad payload" }, 400); }
      if (!payload || typeof payload !== "object") return json({ error: "bad payload" }, 400);
      const now = Date.now(), full = payload.state && typeof payload.state === "object", state = full ? payload.state : payload;
      this.sql.exec("UPDATE devices SET ctr=?, last_seen=?, state=? WHERE did=?", ctr, now, packState(state), did);
      const h = this.load(did) ?? { ch: S.defaultChild(d.model || "Phone"), rt: H.newRuntime() };
      const backAfter = h.rt.last_seen ? now - h.rt.last_seen : 0;   // read before the report moves "last seen" on
      H.mergeSync(h.ch, h.rt, full ? payload : { state: payload }, now);
      if (h.ch.restore && h.rt.state?.backup?.restore?.n === h.ch.restore.n) { h.rt.restored = { ...h.rt.state.backup.restore, at: now }; delete h.ch.restore; }   // done (or failed): not asked again
      if (full) this.storeFixes(did, payload.loc, now);
      let following = this.follow(did);
      if (following && full) { following = FW.receive(following, { ...payload, battery: payload.state.battery }, now); this.setFollow(did, following); FW.overlay(h.rt, following); }
      H.autoSpotify(h.ch, h.rt, this.options(), now);   // Spotify connected but the app missing: the phone fetches it through the store
      const row = this.refreshConfig(did, h, now), boost = H.activeBoost(h.rt, now), cmds = [];
      if (h.rt.release) { cmds.push({ type: "release" }); }
      const haveHash = typeof payload.cfgh === "string" ? payload.cfgh : null, haveVersion = Number.isInteger(state.cfgVersion) ? state.cfgVersion : null;
      const unchanged = haveHash != null ? haveHash === row.hash : haveVersion != null && haveVersion >= row.version;
      LW.track(h.rt, row.cfg, S.resolveMode(row.cfg, boost, now), now, backAfter);
      h.rt.cfgh = row.hash; this.save(did, h);
      const ask = FW.forPhone(following, now);
      const out = { configVersion: row.version, cfgh: row.hash, boost, cmds, rev: this.rev(), ...(ask ? { follow: ask } : {}), ...(unchanged ? { unchanged: true } : { config: row.cfg, cfg: row.cfg }) };
      if (cmds.length) { for (const t of ["devices", "config", "hub", "fixes"]) this.sql.exec(`DELETE FROM ${t} WHERE did=?`, did); this.dropExtras(did); }   // released: the phone is no longer ours
      return json(await this.reply(did, n, out));
    }

    // phone: voice to text. The front door has hashed the audio; this checks the signature, the counter, the current mode's voice setting and the daily limit.
    if (path === "/voice/auth" && m === "POST") {
      const { did, mode, hash } = body;
      if (!VOICE_MODES.includes(mode) || !/^[0-9a-f]{64}$/.test(hash ?? "")) return json({ error: "rejected" }, 403);
      const a = await this.signedBy(body, `voice:${mode}:${hash}`); if (a.res) return a.res; const d = a.d;
      const now = Date.now(), md = this.modeNow(did, d, now);
      if (!(mode === "dictation" ? md.voiceTyping : md.voiceCmds)) return json({ error: "voice_off" }, 403);
      if (!this.bump("voice", did, DAILY_CAP, now)) return json({ error: "used_up" }, 429);
      return json({ ok: true });
    }

    // phone: "Navigate" place search and journeys. Same signature and counter checks; a daily limit per phone.
    if (path === "/geo/auth" && m === "POST") {
      const { did, what, hash } = body;
      if (!GEO_WHAT.includes(what) || !/^[0-9a-f]{64}$/.test(hash ?? "")) return json({ error: "rejected" }, 403);
      const a = await this.signedBy(body, `geo:${what}:${hash}`); if (a.res) return a.res;
      const now = Date.now();
      if (!this.modeNow(did, a.d, now).whereTo) return json({ error: "where_off" }, 403);
      if (!(what === "tile" ? this.bump("tile", did, TILE_CAP, now) : this.bump("geo", did, GEO_CAP, now))) return json({ error: "used_up" }, 429);
      return json({ ok: true });
    }

    // parent: backups. The page sees only when each was made and how many of each thing it holds.
    if (path === "/backup" && m === "GET") return json({ list: this.sql.exec("SELECT id, did, name, t, size, info FROM backups ORDER BY t DESC").toArray().map((r) => ({ ...r, info: JSON.parse(r.info) })) });
    if (path === "/backup/delete" && m === "POST") { this.dropBackups([String(body.id)]); return json({ ok: true }); }

    // parent: the text service account (Cosmic SMS). The password is kept, never returned.
    if (path === "/sms" && m === "GET") return json(this.smsView());
    if (path === "/sms" && m === "POST") {
      if (body.clear) { this.sql.exec("DELETE FROM meta WHERE k='sms'"); return json(this.smsView()); }
      const old = this.smsAccount() ?? {}, user = String(body.user ?? old.user ?? "").trim().slice(0, 80), pass = String(body.pass || old.pass || "").slice(0, 120), sender = String(body.sender ?? old.sender ?? "PhoneGuard").trim().slice(0, 11) || "PhoneGuard";
      if (!user || !pass) return json({ error: "the username and the API password are both needed" }, 400);
      if (!/^[A-Za-z0-9]{1,11}$/.test(sender)) return json({ error: "the sender name is letters and digits, up to 11" }, 400);
      this.sql.exec("INSERT OR REPLACE INTO meta VALUES ('sms', ?)", JSON.stringify({ user, pass, sender })); return json(this.smsView());
    }

    // parent: family options (the Spotify app's public Client ID, switches)
    if (path === "/options" && m === "GET") return json({ ...this.options(), sms: this.smsView(), latest: this.latest(), companion: { version: COMPANION_VERSION, schema: SCHEMA, protocol: PROTOCOL } });
    if (path === "/options" && m === "POST") {
      const o = this.options();
      for (const [k, val] of Object.entries(body)) {
        if (k === "spotify_client_id") { const c = String(val ?? "").trim().toLowerCase(); if (c && !/^[0-9a-f]{32}$/.test(c)) return json({ error: "a Spotify Client ID is 32 letters and digits (0 to 9 and a to f)" }, 400); c ? (o[k] = c) : delete o[k]; }
        else if (k === "history_days") { if (![0, 1, 3, 7, 14].includes(val)) return json({ error: "history_days must be 0, 1, 3, 7 or 14" }, 400); o[k] = val; if (val === 0) this.sql.exec("DELETE FROM fixes"); else this.sql.exec("DELETE FROM fixes WHERE t < ?", Date.now() - val * 86400_000); }
        else if (k === "app_store_auto") { if (typeof val !== "boolean") return json({ error: "app_store_auto must be true or false" }, 400); val ? delete o[k] : (o[k] = false); }
        else if (k === "spotify_app_auto") { if (typeof val !== "boolean") return json({ error: "spotify_app_auto must be true or false" }, 400); val ? delete o[k] : (o[k] = false); }
        else if (k === "updates_enabled") { if (typeof val !== "boolean") return json({ error: "updates_enabled must be true or false" }, 400); val ? (o[k] = true) : delete o[k]; }
        else return json({ error: `unknown option '${k}'` }, 400);
      }
      this.setOptions(o); return json(o);
    }

    // parent: look for the newest Phone Guard release on GitHub (the only thing the companion fetches from the web)
    if (path === "/check-updates" && m === "POST") {
      const head = { "user-agent": "phoneguard-companion" };
      try {
        // First choice: release.json through GitHub's download link (not the API, which rate-limits the shared Cloudflare addresses).
        let rel = null; const direct = await fetch("https://github.com/durkimat/phoneguard/releases/latest/download/release.json", { headers: head }).catch(() => null);
        if (direct?.ok) rel = parseReleaseJson(await direct.json().catch(() => null));
        if (!rel) {   // older releases have no release.json: ask the API (assets: the .apk, its .sha256, worker-version.json)
          const r = await fetch("https://api.github.com/repos/durkimat/phoneguard/releases/latest", { headers: { accept: "application/vnd.github+json", ...head } });
          if (!r.ok) return json({ error: `GitHub answered ${r.status}` }, 502);
          rel = parseRelease(await r.json()); if (!rel) return json({ error: "the newest release has no Phone Guard app or companion files" }, 404);
          if (rel.companion_url?.startsWith("https://")) { const c = await fetch(rel.companion_url, { headers: head }); rel.companion = c.ok ? parseCompanionInfo(await c.json().catch(() => null)) : null; }
          if (rel.sha256_url?.startsWith("https://")) { const t = await fetch(rel.sha256_url, { headers: head }); rel.sha256 = t.ok ? parseSha256Text(await t.text()) : ""; }
        }
        rel.system = await systemImage(head, this.latest()?.system ?? null);   // its own failures never stop the app check above
        rel.checked = Date.now();
        this.sql.exec("INSERT OR REPLACE INTO meta VALUES ('latest', ?)", JSON.stringify(rel)); return json(rel);
      } catch (e) { return json({ error: "could not reach GitHub: " + e.message }, 502); }
    }

    // parent: devices
    if (path === "/devices" && m === "GET") {
      const now = Date.now();
      return json(this.sql.exec("SELECT d.did, d.model, d.app, d.last_seen, d.state, c.version FROM devices d JOIN config c USING (did)").toArray().map((r) => {
        const h = this.load(r.did); const b = h ? H.activeBoost(h.rt, now) : null;
        const cfg = h ? this.refreshConfig(r.did, h, now).cfg : null, mode = cfg ? S.resolveMode(cfg, b, now) : null;
        const following = this.follow(r.did), tracking = FW.forParent(following, now), live = tracking.state === "tracking" || tracking.state === "stopping";
        if (h) FW.overlay(h.rt, following);
        const wanted = live ? { every: 0 } : cfg ? LW.expected(cfg, mode) : null;   // being tracked, positions are expected whatever the mode says
        return {
          ...r, state: readState(r.state), name: h?.ch.name ?? r.model, mode_now: mode, mode_name: cfg?.modes?.[mode]?.name ?? mode, boost: b, override: h?.ch.override ?? null,
          location_alert: h ? LW.warning(h.rt, cfg, mode, now) : null,
          // what the family page maps and says: the newest position and the latest search
          location: h ? { fix: h.rt.fix ?? null, tries: (h.rt.locTries ?? []).slice(-1), expected: wanted !== null, every: wanted?.every ?? 15, sources: LT.cleanSources(h.rt.state?.locSources) } : null,
          plugged: h ? Boolean(PW.summarize(h.rt.power ?? [], now)?.plugged) : false, badge: this.badge(r.did), follow: tracking,
        };
      }));
    }
    const dm = path.match(/^\/devices\/([a-z0-9]+)(?:\/(.+))?$/);
    if (dm) {
      const did = dm[1], sub = dm[2] ?? "";
      const dev = this.sql.exec("SELECT enc_pub FROM devices WHERE did=?", did).toArray()[0];
      if (!dev) return json({ error: "unknown device" }, 404);
      if (m === "POST" && sub === "child" && body.patch?.backup === true) await this.ensureBackupKey();   // before the settings are read: the phone's config carries the public half
      const now = Date.now(), h = this.load(did), opts = this.options();
      if (sub === "enckey" && m === "GET") return json({ encKey: dev.enc_pub });
      if (sub === "config" && m === "GET") { const r = this.refreshConfig(did, h, now); return json({ version: r.version, config: r.cfg }); }
      if (sub === "track" && m === "GET") {
        const from = Number(url.searchParams.get("from")) || 0, to = Number(url.searchParams.get("to")) || Date.now() + 1, max = Math.min(Number(url.searchParams.get("max")) || 4000, 8000);
        const rows = this.sql.exec("SELECT t, lat, lon, acc, prov, mode FROM fixes WHERE did=? AND t>=? AND t<=? ORDER BY t", did, from, to).toArray().map((r) => [r.t, r.lat, r.lon, r.acc, r.prov, r.mode]);
        const step = Math.max(1, Math.ceil(rows.length / max)), points = rows.filter((_, i) => i % step === 0 || i === rows.length - 1);
        const span = this.sql.exec("SELECT MIN(t) a, MAX(t) b, COUNT(*) n FROM fixes WHERE did=?", did).toArray()[0];
        return json({ points, thinned: step > 1, retention_days: this.historyDays(), stored: span.n, first: span.a, last: span.b });
      }
      if (sub === "view" && m === "GET") { const following = this.follow(did); FW.overlay(h.rt, following); const v = H.view(h.ch, h.rt, opts, this.latest(), now); this.save(did, h); return json({ ...v, wake_account: this.smsView().set, quota: this.quota(did, now), active_at: this.activeAt?.get(did) ?? null, badge: this.badge(did), follow: FW.forParent(following, now) }); }
      if (m !== "POST") return json({ error: "not found" }, 404);
      const done = (extra = {}) => {
        this.save(did, h); const r = this.refreshConfig(did, h, now);
        LW.track(h.rt, r.cfg, S.resolveMode(r.cfg, H.activeBoost(h.rt, now), now), now); this.save(did, h);   // a change that switches location on or off starts or ends the wait for positions
        return json({ ok: true, version: r.version, ...extra });
      };
      try {
        if (sub === "follow" || sub === "follow/extend" || sub === "follow/stop") {
          const had = this.follow(did); FW.overlay(h.rt, had);   // keep what the last tracking found before its record is replaced
          const next = sub === "follow" ? FW.ask(had, body.minutes, now, "f" + randomCode(10).toLowerCase()) : sub === "follow/extend" ? FW.extend(had, body.minutes, now) : FW.stop(had, now);
          this.setFollow(did, next); return done({ follow: FW.forParent(next, now) });
        }
        if (sub === "contacts") { H.setContacts(h.ch, body.contacts); return done(); }
        if (sub === "restore") {
          if (body.id == null) { H.setRestore(h.ch, null); return done(); }
          if (!this.sql.exec("SELECT id FROM backups WHERE id=?", String(body.id)).toArray()[0]) throw new Error("that backup is no longer there");
          // the key goes to this one phone, sealed so that only it can use it
          H.setRestore(h.ch, { id: String(body.id), key: await seal({ recipientSpki: dev.enc_pub, did, name: "backup.key", plaintext: this.backupKey().priv }) }, randomCode(8)); return done();
        }
        if (sub === "backup/now") { if (!h.ch.backup) throw new Error("turn backup on for this phone first"); h.ch.backup_now = now; return done(); }
        if (sub === "unlock") { H.setUnlock(h.ch, body); return done(); }
        if (sub === "unlock/code") { const r = await UL.make(h.ch, String(body.mode), Number(body.minutes), now); return json({ ok: true, ...r }); }
        if (sub === "wake") { H.setWake(h.ch, body); return done(); }
        if (sub === "wake/code") { const r = await H.wakeCodeForParent(h.ch, now); this.save(did, h); return json({ ok: true, ...r }); }
        if (sub === "wake/send") { this.save(did, h); const r = await this.maybeWake(did, true); return json({ ok: r.sent, ...r }); }
        if (sub === "badge") { this.setBadge(did, body); return json({ ok: true, badge: this.badge(did) }); }
        if (sub === "child") { H.updateChild(h.ch, body.patch ?? {}, now, opts); return done(); }
        if (sub === "override") { H.setOverride(h.ch, body.mode, now, opts); return done(); }
        if (sub === "boost") { const b = H.boost(h.rt, String(body.mode), Number(body.minutes), now, body.extend !== false); if (!(b.mode in h.ch.modes)) { H.cancelBoost(h.rt); return json({ error: `mode '${body.mode}' does not exist` }, 400); } return done({ boost: b }); }
        if (sub === "boost/cancel") { H.cancelBoost(h.rt); return done(); }
        if (sub === "holiday") { H.setHoliday(h.ch, body.from, body.until); H.updateChild(h.ch, {}, now, opts); return done(); }
        if (sub === "apps/mode") { if (!(body.mode in h.ch.modes)) throw new Error("no such mode"); H.setAppMode(h.ch, String(body.pkg), body.mode, Boolean(body.allowed)); return done(); }
        if (sub === "apps/mode-all") { if (!(body.mode in h.ch.modes)) throw new Error("no such mode"); H.setModeAll(h.ch, h.rt, body.mode, Boolean(body.allowed)); return done(); }
        if (sub === "apps/approve") { H.approveApp(h.ch, String(body.pkg), (body.modes ?? []).filter((x) => x in h.ch.modes)); return done(); }
        if (sub === "apps/dismiss") { H.dismissApp(h.ch, String(body.pkg)); return done(); }
        if (sub === "apps/command" && body.kind === "storeinstall") { const c = H.queueStoreInstall(h.ch, h.rt, String(body.pkg), now); h.ch.spotify_try = now; return done({ command: c }); }
        if (sub === "apps/command" && body.kind === "install") { const c = H.queueStore(h.ch, h.rt, now); return done({ command: c }); }
        if (sub === "apps/command") { const c = H.queueApp(h.ch, body.kind, String(body.pkg), String(body.name ?? ""), now, body); return done({ command: c }); }
        if (sub === "apps/update") { const c = H.queueImageUpdate(h.ch, h.rt, this.latest(), opts, String(body.pkg), now); return done({ command: c }); }
        if (sub === "system/update") { const c = H.queueSystemUpdate(h.ch, h.rt, this.latest(), opts, now); return done({ command: c }); }
        if (sub === "apps/command/cancel") { H.cancelApp(h.ch, String(body.id)); return done(); }
        if (sub === "ring") { const c = H.queueRing(h.ch, now); return done({ command: c }); }
        if (sub === "message") { const c = H.queueMessage(h.ch, { text: body.text, from: body.from }, now); return done({ command: c }); }
        if (sub === "update") { const c = H.queueUpdate(h.ch, h.rt, this.latest(), opts, now, body.override ?? null); return done({ command: c }); }
        if (sub === "copy") { const src = this.load(String(body.from)); if (!src || body.from === did) throw new Error("choose a different phone to copy from"); const parts = H.copySettings(src.ch, h.ch, body.parts ?? [], now, opts); return done({ copied: parts }); }
        if (sub === "rename") { const name = String(body.name ?? "").trim().slice(0, 60); if (!name) throw new Error("a name is needed"); H.updateChild(h.ch, { name, person: body.person ?? h.ch.person }, now, opts); return done(); }
        if (sub === "secret") { H.setSecret(h.ch, String(body.name ?? ""), body.sealed ?? null); return done(); }
        if (sub === "lock") { H.setLock(h.ch, body.op, body.sealed); return done(); }
        if (sub === "email") { H.setEmail(h.ch, body.email, body.sealedPassword, now, opts); return done(); }
        if (sub === "email/clear") { H.clearEmail(h.ch, now, opts); return done(); }
        if (sub === "calendar/add") { const id = H.addCalendar(h.ch, String(body.name ?? ""), body.sealedUrl, now, opts, body.id ? () => String(body.id) : undefined); return done({ id }); }
        if (sub === "calendar/remove") { H.removeCalendar(h.ch, String(body.id), now, opts); return done(); }
        if (sub === "track/clear") { this.sql.exec("DELETE FROM fixes WHERE did=?", did); return json({ ok: true }); }
        if (sub === "release") { h.rt.release = true; this.save(did, h); return json({ ok: true }); }
        if (sub === "forget") { for (const t of ["devices", "config", "hub", "fixes"]) this.sql.exec(`DELETE FROM ${t} WHERE did=?`, did); this.dropExtras(did); return json({ ok: true }); }
      } catch (e) { return json({ error: e.message }, e.status ?? 400); }
    }
    return json({ error: "not found" }, 404);
  }
}
