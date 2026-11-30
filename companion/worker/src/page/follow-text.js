// The words for "Track now". Pure, so they are tested.
import { ago } from "./location-text.js";

export const FOLLOW_APP = "0.6.11";   // the first phone app that can be tracked
export const CHOICES = [5, 15, 30, 60], DEFAULT_MIN = 15, STALE_MS = 60_000;
export const CHOOSING_NOTE = "Starts when the phone next checks in: about a minute if it is being used, otherwise it can be 15 minutes, and much longer if it is asleep (most of all with Location off). The request lapses after an hour. The phone shows a location symbol while it runs. It uses more battery, and GPS can still be wrong.";

const newer = (a, b) => { const p = (v) => String(v ?? "").split(".").map((x) => parseInt(x, 10) || 0), x = p(a), y = p(b); for (let i = 0; i < 3; i++) if ((x[i] ?? 0) !== (y[i] ?? 0)) return (x[i] ?? 0) - (y[i] ?? 0); return 0; };
export const canFollow = (version) => Boolean(version) && newer(version, FOLLOW_APP) >= 0;
export const countdown = (ms) => { const s = Math.max(0, Math.ceil(ms / 1000)); return s >= 3600 ? `${Math.floor(s / 3600)}:${String(Math.floor((s % 3600) / 60)).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}` : `${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`; };

/** For a phone's tracking state: { kind: "idle"|"waiting"|"tracking"|"stopping", tag, note }. `tag` is the label shown, `note` the line under it. */
export function followText(follow, lastSeen, now = Date.now()) {
  const f = follow ?? { state: "none" };
  if (f.state === "waiting") return { kind: "waiting", tag: "Waiting for phone", note: `Asked ${ago(f.asked, now)} for ${f.mins} minutes. ${lastSeen ? `The phone last checked in ${ago(lastSeen, now)}.` : "The phone has not checked in yet."}` };
  if (f.state === "tracking") {
    const quiet = now - f.heard > STALE_MS;
    return { kind: "tracking", tag: `Tracking · ${countdown(f.until - now)} left`, note: quiet ? `No update since ${ago(f.heard, now)}: the phone may have lost its connection. It stops by itself when the time is up.` : "Updates about every 15 seconds." };
  }
  if (f.state === "stopping") return { kind: "stopping", tag: "Stopping", note: now - f.heard > STALE_MS ? `The phone has not been heard from since ${ago(f.heard, now)}. It stops by itself when the time is up.` : "It stops with the phone's next update." };
  if (f.state === "expired") return { kind: "idle", tag: "", note: "The last request lapsed: the phone did not check in within an hour." };
  if (f.state === "ended") return { kind: "idle", tag: "", note: f.cancelled ? "The request was cancelled." : `Tracking ended ${ago(f.at, now)}.` };
  return { kind: "idle", tag: "", note: "" };
}
