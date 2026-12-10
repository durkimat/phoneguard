// A warning for the parent page when a phone should be reporting its position and is not. Reports once stopped for two weeks
// with nothing to say so. Pure: the Worker supplies the settings (the built config), what the phone has sent and the time.

const MIN = 60_000;
/** A warning waits for several missed reports, and never less than an hour: a sleeping phone is often late, and indoors a fix can fail. */
export const warnAfterMs = (everyMin) => Math.max(everyMin * 4, 60) * MIN;
/** A phone away this long (switched off, say) is given the full time again when it comes back, before anything is said. */
export const absentMs = (everyMin) => Math.max(warnAfterMs(everyMin) * 3, 180 * MIN);

/** The position setting of the mode in force, or null when it asks for none. Live reporting is every 0 minutes. */
export function expected(cfg, modeNow) {
  const m = cfg?.modes?.[modeNow];
  return m && (m.location === "gps" || m.location === "network") ? { mode: modeNow, accuracy: m.location, every: Math.max(0, Number(m.locEvery) || 0, Number(m.syncEvery) || 0) } : null; // positions arrive with a sync
}

/**
 * Keeps `rt.loc_since`: since when positions have been expected without a break. Call it whenever the phone checks in (with
 * `backAfterMs`, the time since its previous check-in) and whenever a parent changes something. A report of position is not
 * expected while a mode with location off is in force, so the wait starts afresh after one.
 */
export function track(rt, cfg, modeNow, nowMs, backAfterMs = 0) {
  const want = expected(cfg, modeNow);
  if (!want) { delete rt.loc_since; return; }
  if (!rt.loc_since || backAfterMs > absentMs(want.every)) rt.loc_since = nowMs;
}

/**
 * What to tell the parent when no new position has come for too long, or null. `kind` is
 * "silent": the phone has not checked in either, so nothing could have arrived;
 * "failing": it is checking in and says it is looking, but no new position is found (`attempt` is its latest report);
 * "missing": it is checking in and says nothing about looking: reporting has stopped (or the app is too old to say).
 */
export function warning(rt, cfg, modeNow, nowMs) {
  const want = expected(cfg, modeNow);
  if (!want || !rt?.loc_since) return null;
  const after = warnAfterMs(want.every);
  const lastFix = rt.fix?.[0] ?? null;
  if (nowMs - rt.loc_since < after || (lastFix !== null && nowMs - lastFix < after)) return null;
  const seen = rt.last_seen ?? null, tried = rt.locTries?.at(-1) ?? null;
  const looking = tried !== null && nowMs - tried.t < after;
  const kind = seen === null || nowMs - seen >= after ? "silent" : looking ? "failing" : "missing";
  return { kind, mode: want.mode, name: cfg.modes[want.mode].name || want.mode, accuracy: want.accuracy, every: want.every, last_fix: lastFix, last_seen: seen, ...(kind === "failing" ? { attempt: tried } : {}) };
}
