// "Track now" (docs/location.md): a parent asks a phone to report its position continuously for a while. Pure; the Worker keeps the state apart from
// the phone's settings and history, so that the frequent updates are cheap to store.
//
// state: { id, asked, mins, stopAsked?, report?: { state: "on"|"done", at, started, until }, fix?, tries?, trail?, seen?, battery? }
// The phone starts the clock when it receives the request (its next check-in), and stops by itself when the time is up, connected or not.
import { merge as mergeTries } from "./location-tries.js";
import { validFixes } from "./hub.js";

export const MAX_MIN = 180;                 // up to three hours at a time
export const PENDING_MS = 60 * 60_000;      // a request the phone has not received in an hour lapses
export const GRACE_MS = 2 * 60_000;         // a little room after the end for the last update
export const SHOW_ENDED_MS = 30 * 60_000;   // how long "ended" or "lapsed" is said
export const TRAIL_MAX = 240, ROUGH_M = 200;

const minutes = (x) => { const n = Math.trunc(Number(x)); if (!Number.isFinite(n) || n < 1 || n > MAX_MIN) throw new Error(`choose between 1 and ${MAX_MIN} minutes`); return n; };
const clamp = (x, lo, hi) => Math.min(hi, Math.max(lo, x));

/** Where things stand: none, waiting, tracking, stopping, ended or expired. `left` is in ms; `at` when it came to an end. */
export function status(f, now) {
  if (!f?.id) return { state: "none" };
  const r = f.report;
  if (r) {
    const over = r.state === "done" ? r.at : now > r.until + GRACE_MS ? r.until : null;
    if (over !== null) return now - over > SHOW_ENDED_MS ? { state: "none" } : { state: "ended", id: f.id, at: over, started: r.started };
    return { state: f.stopAsked ? "stopping" : "tracking", id: f.id, mins: f.mins, asked: f.asked, started: r.started, until: r.until, left: Math.max(0, r.until - now), heard: r.at };
  }
  if (f.stopAsked) return now - f.stopAsked > SHOW_ENDED_MS ? { state: "none" } : { state: "ended", id: f.id, at: f.stopAsked, cancelled: true };
  if (now - f.asked >= PENDING_MS) return now - f.asked - PENDING_MS > SHOW_ENDED_MS ? { state: "none" } : { state: "expired", id: f.id, at: f.asked + PENDING_MS };
  return { state: "waiting", id: f.id, mins: f.mins, asked: f.asked, lapses: f.asked + PENDING_MS };
}

export function ask(f, mins, now, id) {
  const s = status(f, now).state;
  if (s === "tracking" || s === "stopping") throw new Error("this phone is already being tracked: extend or stop it");
  return { id, asked: now, mins: minutes(mins) };
}

export function extend(f, add, now) {
  const s = status(f, now).state;
  if (s !== "waiting" && s !== "tracking") throw new Error("there is nothing to extend");
  const total = Math.min(MAX_MIN, f.mins + minutes(add));
  if (total === f.mins) throw new Error(`tracking lasts at most ${MAX_MIN / 60} hours at a time`);
  // the end moves at once here; the phone's next report says the same
  return { ...f, mins: total, ...(f.report ? { report: { ...f.report, until: f.report.until + (total - f.mins) * 60_000 } } : {}) };
}

/** Stop, or cancel a request. It is kept, so that a phone that has just received it is still told to stop. */
export function stop(f, now) {
  const s = status(f, now).state;
  if (s !== "waiting" && s !== "tracking" && s !== "stopping") throw new Error("this phone is not being tracked");
  return { ...f, stopAsked: f.stopAsked ?? now };
}

/** What goes to the phone with a reply, or null when there is nothing to tell it. */
export function forPhone(f, now) {
  if (!f?.id || f.report?.state === "done") return null;
  if (f.stopAsked) return now - f.asked < PENDING_MS + MAX_MIN * 60_000 ? { id: f.id, mins: f.mins, stop: true } : null;
  const s = status(f, now).state;
  return s === "waiting" || s === "tracking" ? { id: f.id, mins: f.mins } : null;
}

/**
 * Takes in what the phone sent: `sent` is { follow: { id, state, left, ran }, loc, locTry, battery } (untrusted). Positions and searches count whether or
 * not the id still matches; the report only for the request it answers. The trail is dropped once tracking is over.
 */
export function receive(f, sent, now) {
  if (!f?.id) return f ?? null;
  const out = { ...f, seen: now }, r = sent?.follow;
  if (r && r.id === f.id) {
    const left = clamp(Math.trunc(Number(r.left)) || 0, 0, MAX_MIN * 60), ran = clamp(Math.trunc(Number(r.ran)) || 0, 0, (MAX_MIN + 60) * 60);
    out.report = { state: r.state === "done" ? "done" : "on", at: now, started: f.report?.started ?? now - ran * 1000, until: now + (r.state === "done" ? 0 : left * 1000) };
  }
  if (typeof sent?.battery === "number" && sent.battery >= 0 && sent.battery <= 100) out.battery = Math.round(sent.battery);
  const fixes = validFixes(sent?.loc);
  const newest = fixes.at(-1);
  if (newest && newest[0] > (out.fix?.[0] ?? 0)) out.fix = newest;
  out.tries = mergeTries(out.tries, sent?.locTry).slice(-3);
  if (out.report?.state === "on") {
    const from = out.report.started - 60_000, have = new Map((out.trail ?? []).map((p) => [p[0], p]));
    for (const p of fixes) if (p[0] >= from && p[3] <= ROUGH_M) have.set(p[0], [p[0], p[1], p[2], p[3]]);
    out.trail = [...have.values()].sort((a, b) => a[0] - b[0]).slice(-TRAIL_MAX);
  } else delete out.trail;
  return out;
}

/** What the parent page is given. */
export function forParent(f, now) {
  const s = status(f, now);
  return s.state === "tracking" || s.state === "stopping" ? { ...s, trail: (f.trail ?? []).map((p) => [p[0], p[1], p[2]]) } : s;
}

/** Lays the newest news from tracking over what the last full check-in left (`rt`), so every view of the phone agrees. */
export function overlay(rt, f) {
  if (!rt || !f) return rt;
  if (f.fix && f.fix[0] > (rt.fix?.[0] ?? 0)) rt.fix = f.fix;
  if (f.tries?.length) rt.locTries = mergeTries(rt.locTries, f.tries);
  if (f.seen && f.seen > (rt.last_seen ?? 0)) { rt.last_seen = f.seen; if (f.battery !== undefined) rt.state = { ...(rt.state ?? {}), battery: f.battery }; }
  return rt;
}
