// Waking a phone by text (docs/wake-by-text.md). Pure functions, mirrored on the phone in core/WakeCode.kt.
//
// The text means one thing: "check in now". What to do is fetched from the companion after the phone has synced, so a forged
// text can do no more than make the phone sync. The text is "pg-wake NNNNNNNN": eight digits taken from HMAC-SHA256 over a
// counter with a key only this phone and this companion hold. The phone accepts a code once, and only for a counter ahead of
// the last it took (up to WINDOW ahead, so texts that never arrived do not lock it out). Anything else is an ordinary text.

import { hex } from "../crypto.js";

export const PREFIX = "pg-wake ";
export const WINDOW = 20;
export const MIN_GAP_MS = 2 * 60_000;          // text only if the next check-in is further away than this
export const QUIET_MS = 2 * 60_000;            // a phone that checked in this recently is in use: no text
export const OLD_APP_CYCLE_MIN = 15;           // apps before 0.8.0 check in every 15 minutes
export const MAX_PER_HOUR = 3;

const enc = new TextEncoder();
export const newKey = () => hex(crypto.getRandomValues(new Uint8Array(32)));
const unhex = (h) => Uint8Array.from(h.match(/../g).map((x) => parseInt(x, 16)));

/** The eight digits for a counter. */
export async function digits(keyHex, counter) {
  const k = await crypto.subtle.importKey("raw", unhex(keyHex), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const mac = new Uint8Array(await crypto.subtle.sign("HMAC", k, enc.encode("wake|" + counter)));
  const n = ((mac[0] << 24) | (mac[1] << 16) | (mac[2] << 8) | mac[3]) >>> 0;
  return String(n % 100_000_000).padStart(8, "0");
}
export const messageFor = async (keyHex, counter) => PREFIX + (await digits(keyHex, counter));

/** Which counter in the window a text is for, or 0 (the same check the phone makes). */
export async function match(keyHex, last, text) {
  const m = /^pg-wake (\d{8})$/.exec(text); if (!m) return 0;
  for (let c = last + 1; c <= last + WINDOW; c++) if ((await digits(keyHex, c)) === m[1]) return c;
  return 0;
}

/** When the phone will next check in: the next point of its grid (app 0.8.0 and later), or 15 minutes after the last one. */
export function nextCheckIn({ now, lastSeen, cycleMin, grid }) {
  if (grid && cycleMin > 0) { const c = cycleMin * 60_000; return (Math.floor(now / c) + 1) * c; }
  return (lastSeen ?? 0) + OLD_APP_CYCLE_MIN * 60_000;
}

/** Whether to send a wake text now. sent: times (ms) of recent texts to this phone. Returns {send, why}. */
export function decide({ on, number, now, lastSeen, cycleMin, grid, sent = [], url = "" }) {
  if (!on) return { send: false, why: "off" };
  if (!number) return { send: false, why: "no number" };
  if (lastSeen != null && now - lastSeen < QUIET_MS) return { send: false, why: "in use" };
  const next = nextCheckIn({ now, lastSeen, cycleMin, grid });
  if (next - now <= MIN_GAP_MS && next > now) return { send: false, why: "checks in soon" };
  if (sent.filter((t) => now - t < 3_600_000).length >= MAX_PER_HOUR) return { send: false, why: "limit" };
  return { send: true, why: "" };
}
