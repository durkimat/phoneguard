// What happened each time the phone looked for its position: kept so that the parent is told, whether or not one was found. Pure.
const num = (x) => typeof x === "number" && Number.isFinite(x);
const RESULTS = ["fresh", "old", "none"], WHY = ["timeout", "off", "permission", "no_source", "error"], SOURCES = ["gps", "network", "fused"], STATES = ["on", "off", "absent"];
export const KEEP = 20;

export function cleanSources(s) {
  if (!s || typeof s !== "object") return null;
  const out = {}; for (const k of SOURCES) if (STATES.includes(s[k])) out[k] = s[k];
  return Object.keys(out).length ? out : null;
}

/** One report from the phone (untrusted), or null: { t, r, mode, why, secs, prov, acc, taken, seen, used, src, settled, first: { acc, apart, wait } }. */
export function clean(x) {
  if (!x || typeof x !== "object" || !num(x.t) || x.t <= 0 || !RESULTS.includes(x.r)) return null;
  const out = { t: Math.trunc(x.t), r: x.r, mode: x.mode === "network" ? "network" : "gps" };
  if (WHY.includes(x.why)) out.why = x.why;
  for (const k of ["secs", "acc", "seen", "used", "sig", "top"]) if (num(x[k]) && x[k] >= 0) out[k] = Math.round(x[k]);
  if (typeof x.prov === "string") out.prov = x.prov.slice(0, 12);
  if (num(x.taken) && x.taken > 0) out.taken = Math.trunc(x.taken);
  const src = cleanSources(x.src); if (src) out.src = src;
  // how a GPS search's wait went (app 0.6.13): the first good position, how far it was from the one sent, and the seconds between
  const f = x.first, good = (v) => num(v) && v >= 0;
  if (typeof x.settled === "boolean" && f && typeof f === "object" && good(f.acc) && good(f.apart) && good(f.wait)) { out.settled = x.settled; out.first = { acc: Math.round(f.acc), apart: Math.round(f.apart), wait: Math.round(f.wait) }; }
  return out;
}

/** The newest [KEEP], oldest first; a report sent twice (the reply was lost) is kept once. */
export function merge(have, sent) {
  if (!Array.isArray(sent) || !sent.length) return have ?? [];
  const by = new Map((have ?? []).map((x) => [x.t, x]));
  for (const x of sent.map(clean)) if (x) by.set(x.t, x);
  return [...by.values()].sort((a, b) => a.t - b.t).slice(-KEEP);
}
