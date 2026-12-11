// The unlock code (docs/unlock-code.md): six digits made here, typed on the phone as *#NNNNNN, that move it to a mode for a while with
// no data. The phone and this file derive the same digits from a per-phone key, the time (5-minute windows), the mode and the length,
// so a code for one mode or length cannot be used for another. Mirrored on the phone in core/UnlockCode.kt.

export const WINDOW_MS = 300_000;
export const MINUTES = [30, 60, 120, 240];
const enc = new TextEncoder();
const unhex = (h) => Uint8Array.from(h.match(/../g).map((x) => parseInt(x, 16)));

export async function digits(keyHex, window, mode, minutes) {
  const k = await crypto.subtle.importKey("raw", unhex(keyHex), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const mac = new Uint8Array(await crypto.subtle.sign("HMAC", k, enc.encode(`unlock|${window}|${mode}|${minutes}`)));
  const n = ((mac[0] << 24) | (mac[1] << 16) | (mac[2] << 8) | mac[3]) >>> 0;
  return String(n % 1_000_000).padStart(6, "0");
}

/** The code for a mode and length right now. It works for the rest of this window and the next (5 to 10 minutes), more if the phone's clock is a little off. */
export async function make(ch, mode, minutes, nowMs) {
  const u = ch.unlock;
  if (!u?.on || !u.key) throw new Error("the unlock code is not switched on for this phone");
  if (!u.modes.includes(mode)) throw new Error("that mode is not one a code may unlock");
  if (!MINUTES.includes(minutes)) throw new Error(`the length is one of ${MINUTES.join(", ")} minutes`);
  const window = Math.floor(nowMs / WINDOW_MS);
  return { code: await digits(u.key, window, mode, minutes), until: (window + 2) * WINDOW_MS };
}

/** The parent's switch and the modes a code may unlock (never the strictest ones by default: Day only). */
export function setUnlock(ch, { on, modes } = {}, newKey) {
  const u = { ...(ch.unlock ?? { modes: [] }) };
  if (modes !== undefined) {
    if (!Array.isArray(modes) || modes.some((m) => !(m in ch.modes))) throw new Error("choose from this phone's modes");
    u.modes = [...new Set(modes)];
  }
  if (on !== undefined) u.on = Boolean(on);
  if (u.on && !u.modes.length) u.modes = "day" in ch.modes ? ["day"] : [];
  if (u.on && !u.modes.length) throw new Error("choose at least one mode a code may unlock");
  if (u.on && !u.key) u.key = newKey();
  ch.unlock = u;
}
