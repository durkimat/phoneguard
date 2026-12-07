// The system update: a whole new system image for the phone, published as a GitHub release tagged image-... with a system-update.json asset.
// The Worker only checks that the file is well formed and points at this project's releases; the phone checks the package itself before it installs anything.
const URL_START = "https://github.com/durkimat/phoneguard/releases/download/image-";
const HEX = /^[0-9a-f]{64}$/, DATE = /^\d{4}-\d{2}-\d{2}$/, HEADER = /^(FILE_HASH|FILE_SIZE|METADATA_HASH|METADATA_SIZE)=[A-Za-z0-9+/=]+$/;
const STATES = ["downloading", "waiting", "installing", "restart", "done", "failed"];
const pos = (v) => Number.isSafeInteger(v) && v > 0;
const text = (v, n = 200) => String(v ?? "").replace(/[\u0000-\u001f\u007f]+/g, " ").trim().slice(0, n);
const short = (v, n) => typeof v === "string" && v.length > 0 && v.length <= n;

/** The release's system-update.json, checked. Returns a copy with only the known fields, or null. */
export function cleanSystemUpdate(o) {
  if (!o || typeof o !== "object" || Array.isArray(o) || o.format !== 1 || !pos(o.build)) return null;
  if (typeof o.url !== "string" || !o.url.startsWith(URL_START) || o.url.includes("..")) return null;
  if (!pos(o.size) || !pos(o.payloadOffset) || !pos(o.payloadSize) || o.payloadOffset + o.payloadSize > o.size) return null;
  if (!HEX.test(String(o.sha256))) return null;
  const h = o.headers;
  if (!Array.isArray(h) || h.length !== 4 || !h.every((x) => typeof x === "string" && HEADER.test(x)) || new Set(h.map((x) => x.split("=")[0])).size !== 4) return null;
  if (typeof o.label !== "string" || o.label.length > 40 || !DATE.test(String(o.securityPatch))) return null;
  if (!short(o.device, 200) || !short(o.vendor, 200)) return null;
  return { format: 1, build: o.build, label: o.label, securityPatch: o.securityPatch, device: o.device, vendor: o.vendor, url: o.url, size: o.size, sha256: o.sha256, payloadOffset: o.payloadOffset, payloadSize: o.payloadSize, headers: [...h] };
}

/** What the phone said about its system: state.system = {build, securityPatch, device, vendor, status}, cleaned. Null for an older phone app. */
export function reportedSystem(state) {
  const s = state?.system;
  if (!s || typeof s !== "object" || !Number.isSafeInteger(s.build) || s.build < 0) return null;
  const t = s.status, ok = t && typeof t === "object" && STATES.includes(t.state);
  const status = ok ? { id: text(t.id), build: Number.isSafeInteger(t.build) ? t.build : 0, state: t.state, pct: Math.min(100, Math.max(0, Math.trunc(Number(t.pct)) || 0)), detail: text(t.detail), at: Number.isSafeInteger(t.at) ? t.at : 0 } : null;
  return { build: s.build, securityPatch: text(s.securityPatch), device: text(s.device), vendor: text(s.vendor), status };
}

/** The newer system for this phone, or null: the newest build must be newer, and for the same device and vendor. */
export function systemAvailable(state, latest) {
  const u = latest?.system, r = reportedSystem(state);
  if (!u || !r || !(u.build > r.build) || u.device !== r.device || u.vendor !== r.vendor) return null;
  return { build: u.build, label: u.label, securityPatch: u.securityPatch, size: u.size };
}

/** The parent page's view of the system: what runs, what is offered, what the phone last said, and whether an install is waiting. Null for an older phone app. */
export function systemUpdateFor(rt, latest, commands = []) {
  const r = reportedSystem(rt?.state);
  if (!r) return null;
  return { current: { build: r.build, securityPatch: r.securityPatch }, available: systemAvailable(rt.state, latest), status: r.status, queued: commands.some((c) => c.kind === "sysupdate") };
}
