// Home Assistant access keys: "pgk_" followed by 40 random base64url characters. Only the SHA-256 of a key is stored; the key itself is
// returned once, when it is made. A key opens the Home Assistant routes (/api/ha/v1) and nothing else: the front door refuses it on every
// other route, and the Home Assistant routes refuse every credential that is not one of these keys.
import { b64u } from "./passkey.js";
import { sha256, hex } from "./crypto.js";

export const KEY_PREFIX = "pgk_", KEY_MAX = 10, NAME_MAX = 40, SCOPES = ["read", "control"];
const KEY_LENGTH = KEY_PREFIX.length + 40;

/** 30 random bytes are exactly 40 base64url characters. */
export const newKey = () => KEY_PREFIX + b64u(crypto.getRandomValues(new Uint8Array(30)));
export const looksLikeKey = (t) => typeof t === "string" && t.length === KEY_LENGTH && t.startsWith(KEY_PREFIX) && /^[A-Za-z0-9_-]+$/.test(t.slice(KEY_PREFIX.length));
const hashOf = async (t) => hex(await sha256(t));

/** The keys the parent can see: never the key or its hash. */
export function listKeys(sql) {
  return sql.exec("SELECT id, name, scope, created, last_used FROM ha_keys ORDER BY created, id").toArray();
}

/** Makes a key. Returns {id, name, scope, key}: the only time the key is returned. */
export async function createKey(sql, { name, scope } = {}, now) {
  const n = String(name ?? "").replace(/[\u0000-\u001f\u007f]/g, "").trim();
  if (!n || n.length > NAME_MAX) throw new Error(`a name of 1 to ${NAME_MAX} characters is needed`);
  if (!SCOPES.includes(scope)) throw new Error('scope must be "read" or "control"');
  if (Number(sql.exec("SELECT COUNT(*) AS n FROM ha_keys").toArray()[0].n) >= KEY_MAX) throw new Error(`at most ${KEY_MAX} keys; remove one first`);
  const key = newKey(), id = b64u(crypto.getRandomValues(new Uint8Array(6)));
  sql.exec("INSERT INTO ha_keys (id, name, scope, hash, created, last_used) VALUES (?,?,?,?,?,NULL)", id, n, scope, await hashOf(key), now);
  return { id, name: n, scope, key };
}

/** Removes a key at once: its next use is refused. Returns false when there is no such key. */
export function removeKey(sql, id) {
  const r = sql.exec("SELECT id FROM ha_keys WHERE id=?", String(id ?? "")).toArray()[0];
  if (!r) return false;
  sql.exec("DELETE FROM ha_keys WHERE id=?", r.id);
  return true;
}

/** The row {id, name, scope, last_used} for a live key, or null. */
export async function keyFor(sql, token) {
  if (!looksLikeKey(token)) return null;
  return sql.exec("SELECT id, name, scope, last_used FROM ha_keys WHERE hash=?", await hashOf(token)).toArray()[0] ?? null;
}
export const touchKey = (sql, id, now) => sql.exec("UPDATE ha_keys SET last_used=? WHERE id=?", now, id);
