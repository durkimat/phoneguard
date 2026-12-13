// Front door: routes phone calls (signed, no login) and parent calls (bearer token) to the family's Durable Object.
import { safeEqual } from "./crypto.js";
import { COMPANION_VERSION, SCHEMA, PROTOCOL } from "./version.js";
import { INDEX, APP, TIMETABLE, SPOTIFY, SEAL, CRYPTO, QR, ENROL, GUIDE, UI, PASSKEY, PHONE as PHONE_JS, LOOKOPT, TRACK, TRACKVIEW, LOCTEXT, LOCCARD, FAMILY, FAMILYMODEL, NEEDS, APPSMODEL, PHONEMODEL, SYNCMODEL, CONTACTSMODEL, RULESMODEL, BACKUPMODEL, FACE, BADGE, MAPTILES, FOLLOWTEXT, FOLLOWCONTROLS, LEAFLET, LEAFLETCSS, PROVIDERS } from "./page-assets.js";
export { Family } from "./family.js";
import { handleVoice } from "./voice.js";
import { handleGeo, handleTile } from "./geo.js";
import { MAX_BYTES as BACKUP_MAX } from "./hub/backup.js";

const PHONE = [/^\/api\/info$/, /^\/api\/version$/, /^\/api\/pair$/, /^\/api\/pair\/[A-Z0-9]+$/, /^\/api\/sync$/, /^\/api\/check$/, /^\/api\/follow$/, /^\/api\/phone\/restore$/];
const PARENT = [/^\/api\/enrol\/new$/, /^\/api\/pairings(\/[A-Z0-9]+\/confirm)?$/, /^\/api\/devices(\/[a-z0-9]+(\/[a-z0-9-]+(\/[a-z-]+(\/[a-z-]+)?)?)?)?$/, /^\/api\/options$/, /^\/api\/sms$/, /^\/api\/check-updates$/, /^\/api\/backup(\/(key|delete))?$/,
  /^\/api\/passkey\/(register(\/options)?|invite|remove)$/, /^\/api\/passkeys$/, /^\/api\/session\/(signout|signout-all)$/, /^\/api\/tokens(\/remove)?$/];
// Passkey sign-in and the one-time add-a-device link need no login: they are how a browser gets one.
const OPEN = [/^\/api\/passkey\/login(\/options)?$/, /^\/api\/passkey\/invite\/(options|register)$/];

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (!url.pathname.startsWith("/api/")) return staticPage(url.pathname);
    const auth = req.headers.get("authorization") ?? "", bearer = auth.startsWith("Bearer ") ? auth.slice(7) : "";
    // A Home Assistant key (pgk_...) opens the Home Assistant routes only. Every other route refuses it here, before anything else looks at it.
    if (url.pathname.startsWith("/api/ha/")) return haRoute(req, url, env, bearer);
    if (bearer.startsWith("pgk_")) return Response.json({ error: "a Home Assistant key works only on the Home Assistant routes" }, { status: 401 });
    if (url.pathname === "/api/version") {   // public: the setup tool and the page use it. `schema` is what this code knows; `data_schema` is what the family's data is at.
      const mine = { version: COMPANION_VERSION, schema: SCHEMA, protocol: PROTOCOL };
      try { const d = await (await env.FAMILY.get(env.FAMILY.idFromName("family")).fetch("https://family/version")).json(); Object.assign(mine, { data_schema: d.data_schema, storage_version: d.code_version, ...(d.needs_newer_code ? { needs_newer_code: true } : {}) }); } catch { /* the version still answers */ }
      return Response.json(mine, { headers: { "cache-control": "no-store" } });
    }
    if (url.pathname === "/api/voice/transcribe") return req.method === "POST" ? handleVoice(req, env, env.FAMILY.get(env.FAMILY.idFromName("family"))) : Response.json({ error: "not found" }, { status: 404 });   // binary body, so it skips the text-only forwarding below
    if (url.pathname === "/api/phone/backup") {   // signed by the phone; the body is binary, so it skips the text-only forwarding below
      if (req.method !== "POST") return Response.json({ error: "not found" }, { status: 404 });
      if (Number(req.headers.get("content-length")) > BACKUP_MAX) return Response.json({ error: "too_long" }, { status: 413 });
      return env.FAMILY.get(env.FAMILY.idFromName("family")).fetch(new Request("https://family/phone/backup", { method: "POST", headers: req.headers, body: await req.arrayBuffer() }));
    }
    if (url.pathname.startsWith("/api/geo/tile/")) return req.method === "GET" ? handleTile(req, env.FAMILY.get(env.FAMILY.idFromName("family"))) : Response.json({ error: "not found" }, { status: 404 });
    if (url.pathname === "/api/geo/search" || url.pathname === "/api/geo/route") return req.method === "POST" ? handleGeo(req, env.FAMILY.get(env.FAMILY.idFromName("family")), url.pathname.slice(9)) : Response.json({ error: "not found" }, { status: 404 });
    const isPhone = PHONE.some((r) => r.test(url.pathname)) || OPEN.some((r) => r.test(url.pathname)), isParent = PARENT.some((r) => r.test(url.pathname));
    if (!isPhone && !isParent) return Response.json({ error: "not found" }, { status: 404 });
    const stub = env.FAMILY.get(env.FAMILY.idFromName("family")), headers = { "content-type": "application/json", "x-pg-origin": url.origin };
    if (isParent) {
      const isKey = env.ADMIN_TOKEN && safeEqual(auth, `Bearer ${env.ADMIN_TOKEN}`);
      if (!isKey) {   // a passkey sign-in gives the browser a session token instead of the long key
        const ok = env.ADMIN_TOKEN && bearer.startsWith("s.") && (await (await stub.fetch(new Request("https://family/auth/session", { method: "POST", headers, body: JSON.stringify({ token: bearer }) }))).json().catch(() => ({}))).ok;
        if (!ok) return Response.json({ error: "parent login required" }, { status: 401 });
        headers["x-pg-bearer"] = bearer;
      }
    }
    const inner = new Request("https://family" + url.pathname.slice(4) + url.search, { method: req.method, headers, body: req.method === "POST" ? await req.text() : undefined });
    return stub.fetch(inner);
  },
};

// The Home Assistant routes: the key is checked by the family object (it holds the keys). The body is kept under 1 KB and never parsed here.
async function haRoute(req, url, env, bearer) {
  if (!bearer.startsWith("pgk_")) return Response.json({ error: "a Home Assistant key is needed" }, { status: 401 });
  const len = Number(req.headers.get("content-length") ?? 0);
  if (len > 1024) return Response.json({ error: "the request is larger than 1 KB" }, { status: 400 });
  const text = req.method === "POST" ? await req.text() : "";
  if (new TextEncoder().encode(text).length > 1024) return Response.json({ error: "the request is larger than 1 KB" }, { status: 400 });
  const stub = env.FAMILY.get(env.FAMILY.idFromName("family"));
  return stub.fetch(new Request("https://family" + url.pathname.slice(4) + url.search, { method: req.method, headers: { "content-type": "application/json", "x-pg-ha-key": bearer }, body: req.method === "POST" ? text : undefined }));
}

const SECURITY = { "content-security-policy": "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: https://tile.openstreetmap.org; connect-src 'self' https://accounts.spotify.com https://api.postcodes.io https://geocoding-api.open-meteo.com; frame-ancestors 'none'", "referrer-policy": "no-referrer", "x-content-type-options": "nosniff", "cache-control": "no-store" };
const JS = "text/javascript; charset=utf-8";
const FILES = { "/": [INDEX, "text/html; charset=utf-8"], "/app.js": [APP, JS], "/spotify/callback": [INDEX, "text/html; charset=utf-8"], "/timetable.js": [TIMETABLE, JS], "/spotify.js": [SPOTIFY, JS], "/seal.js": [SEAL, JS], "/crypto.js": [CRYPTO, JS], "/qr.js": [QR, JS], "/guide": [GUIDE, "text/html; charset=utf-8"], "/enrol.js": [ENROL, JS], "/ui.js": [UI, JS], "/passkey.js": [PASSKEY, JS], "/phone.js": [PHONE_JS, JS], "/look-options.js": [LOOKOPT, JS], "/track.js": [TRACK, JS], "/providers.js": [PROVIDERS, JS], "/track-view.js": [TRACKVIEW, JS], "/location-text.js": [LOCTEXT, JS], "/family.js": [FAMILY, JS], "/family-model.js": [FAMILYMODEL, JS], "/needs-model.js": [NEEDS, JS], "/apps-model.js": [APPSMODEL, JS], "/phone-model.js": [PHONEMODEL, JS], "/rules-model.js": [RULESMODEL, JS], "/sync-model.js": [SYNCMODEL, JS], "/contacts-model.js": [CONTACTSMODEL, JS], "/backup-model.js": [BACKUPMODEL, JS], "/face.js": [FACE, JS], "/badge.js": [BADGE, JS], "/map-tiles.js": [MAPTILES, JS], "/follow-text.js": [FOLLOWTEXT, JS], "/follow-controls.js": [FOLLOWCONTROLS, JS], "/location-card.js": [LOCCARD, JS], "/map.js": [LEAFLET, JS], "/map.css": [LEAFLETCSS, "text/css; charset=utf-8"] };
function staticPage(path) {
  const f = FILES[path];
  return f ? new Response(f[0], { headers: { "content-type": f[1], ...SECURITY } }) : new Response("Not found", { status: 404, headers: SECURITY });
}
