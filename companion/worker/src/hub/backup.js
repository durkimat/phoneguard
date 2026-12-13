// Phone backups. The phone encrypts them to the family's backup key before they leave it; the private half is locked with a recovery code
// that only the parent holds (page/backup-model.js), so this Worker keeps ciphertext it cannot open. There is no route that shows contents.
export const MAX_BYTES = 4 * 1024 * 1024;   // one backup, compressed and encrypted (texts, contacts and settings are far smaller)
export const CHUNK = 512 * 1024;            // a stored row stays well under the 2 MB limit
export const PER_DAY = 12;
const DAY = 86400_000, KEEP_NEWEST = 5, KEEP_WEEKS = 5;

const fail = (m) => { throw new Error(m); };
const b64ok = (s, max) => typeof s === "string" && s.length > 0 && s.length <= max && /^[A-Za-z0-9+/]+={0,2}$/.test(s);

/** The parent's key record: the public half in clear, the private half locked with the recovery code. */
export function cleanKey(k) {
  if (!k || !b64ok(k.pub, 200) || !b64ok(k.salt, 40) || !b64ok(k.iv, 40) || !b64ok(k.wrapped, 400)) fail("not a backup key");
  return { pub: k.pub, salt: k.salt, iv: k.iv, wrapped: k.wrapped };
}
/** What goes with the ciphertext so that it can be opened again: the one-off public key, salt and nonce. */
export function cleanHead(h) {
  if (!h || !b64ok(h.epk, 200) || !b64ok(h.salt, 40) || !b64ok(h.iv, 40)) fail("not a backup");
  return { epk: h.epk, salt: h.salt, iv: h.iv };
}
/** How many of each thing are in it: all the parent's page ever says about a backup. */
export function cleanInfo(i) {
  const out = {};
  for (const k of ["contacts", "texts", "calls", "events", "alarms"]) if (Number.isInteger(i?.[k]) && i[k] >= 0) out[k] = i[k];
  return out;
}
/** Of one phone's backups ({id, t}), the ids to drop: the newest five stay, and the newest of each week for five weeks. */
export function toDrop(rows, now) {
  const sorted = [...rows].sort((a, b) => b.t - a.t), weeks = new Set(), drop = [];
  sorted.forEach((r, i) => {
    const week = Math.floor(Math.max(0, now - r.t) / (7 * DAY)), first = !weeks.has(week);
    weeks.add(week);
    if (i >= KEEP_NEWEST && !(first && week < KEEP_WEEKS)) drop.push(r.id);
  });
  return drop;
}
