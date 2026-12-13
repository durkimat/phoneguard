// The backup key, made and unlocked in the parent's browser (pure WebCrypto, tested in test/backup.test.mjs). The companion keeps the public
// half and the private half locked with a recovery code it never sees.
const EC = { name: "ECDH", namedCurve: "P-256" }, ROUNDS = 200_000;
const enc = new TextEncoder();
const b64 = (buf) => { let s = ""; for (const x of new Uint8Array(buf)) s += String.fromCharCode(x); return btoa(s); };
const unb64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
const ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"; // no 0 O 1 I L
const randomCode = (n) => [...crypto.getRandomValues(new Uint8Array(n))].map((x) => ALPHABET[x % ALPHABET.length]).join("");

/** "12 contacts, 340 texts, 25 calls". */
export function holds(info) {
  const words = { contacts: "contact", texts: "text", calls: "call", events: "calendar event", alarms: "alarm" };
  return Object.entries(words).filter(([k]) => info?.[k] > 0).map(([k, w]) => `${info[k]} ${w}${info[k] === 1 ? "" : "s"}`).join(", ") || "settings only";
}
export const tidyCode = (c) => String(c ?? "").toUpperCase().replace(/[^A-Z0-9]/g, "");

async function lockKey(code, salt, use) {
  const base = await crypto.subtle.importKey("raw", enc.encode(tidyCode(code)), "PBKDF2", false, ["deriveKey"]);
  return crypto.subtle.deriveKey({ name: "PBKDF2", hash: "SHA-256", salt, iterations: ROUNDS }, base, { name: "AES-GCM", length: 256 }, false, [use]);
}

/** A new key pair: {code (show once, "XXXX-XXXX-..."), record (for the companion)}. */
export async function makeBackupKey() {
  const code = randomCode(20).match(/.{4}/g).join("-"), kp = await crypto.subtle.generateKey(EC, true, ["deriveBits"]);
  const salt = crypto.getRandomValues(new Uint8Array(16)), iv = crypto.getRandomValues(new Uint8Array(12));
  const wrapped = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, await lockKey(code, salt, "encrypt"), await crypto.subtle.exportKey("pkcs8", kp.privateKey));
  return { code, record: { pub: b64(await crypto.subtle.exportKey("spki", kp.publicKey)), salt: b64(salt), iv: b64(iv), wrapped: b64(wrapped) } };
}

/** The private key (base64 PKCS8), or an error if the code is wrong. */
export async function openBackupKey(record, code) {
  try { return b64(await crypto.subtle.decrypt({ name: "AES-GCM", iv: unb64(record.iv) }, await lockKey(code, unb64(record.salt), "decrypt"), unb64(record.wrapped))); }
  catch { throw new Error("That recovery code is not right."); }
}
