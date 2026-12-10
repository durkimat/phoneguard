// The sync schedule of a mode (src/page/sync-model.js): one cycle, and for each job which turn it takes. Pure, used by the Worker (to give
// the phone minutes) and by the parent page. Stored on a mode as sync_every (minutes) and sync_loc / sync_cal / sync_mail / sync_wa (turns).

export const CYCLES = [[5, "5 min"], [10, "10 min"], [15, "15 min"], [30, "30 min"], [60, "1 hour"], [240, "4 hours"]];
export const BUTTON = 0, OFF = -1, LIVE = -2, DAILY = -3;
const TURNS = [[1, "Every sync"], [2, "Every 2nd sync"], [4, "Every 4th sync"], [8, "Every 8th sync"], [16, "Every 16th sync"]];

export const JOBS = [
  { key: "sync_loc", label: "Location", options: [[LIVE, "Live"], ...TURNS, [DAILY, "Once a day"], [BUTTON, "Only on button"]] },
  { key: "sync_cal", label: "Calendar", options: [...TURNS, [BUTTON, "Only on button"], [OFF, "Off"]] },
  { key: "sync_mail", label: "Email", options: [...TURNS, [BUTTON, "Only on button"], [OFF, "Off"]] },
  { key: "sync_wa", label: "WhatsApp", options: [...TURNS, [BUTTON, "Only on button"], [OFF, "Off"]] },
];
export const SYNC_KEYS = ["sync_every", ...JOBS.map((j) => j.key)];

const nearestTurn = (minutes, every) => TURNS.map(([t]) => t).reduce((best, t) => (Math.abs(t * every - minutes) < Math.abs(best * every - minutes) ? t : best), 1);
const locationOn = (m) => m.location === "gps" || m.location === "network";

/** The five settings of a mode: those stored, or what the mode's older settings (loc_every, wa) amount to. */
export function syncSettings(m = {}) {
  const locEvery = Number.isFinite(m.loc_every) ? m.loc_every : 30;
  const every = CYCLES.some(([c]) => c === m.sync_every) ? m.sync_every : locationOn(m) && locEvery > 0 && locEvery < 15 ? (locEvery >= 10 ? 10 : 5) : 15;
  const wa = m.wa ?? "open";
  const derived = {
    sync_every: every,
    sync_loc: locEvery === 0 ? LIVE : locEvery >= 1440 ? DAILY : nearestTurn(locEvery, every),
    sync_cal: nearestTurn(60, every),
    sync_mail: nearestTurn(60, every),
    sync_wa: wa === "off" ? OFF : wa === "open" ? BUTTON : nearestTurn(Number(wa), every),
  };
  for (const j of JOBS) if (j.options.some(([v]) => v === m[j.key])) derived[j.key] = m[j.key];
  return derived;
}

/** What those settings mean in minutes. For calendar, email and WhatsApp: 0 only on the button, -1 off. For location: 0 is live. */
export function syncMinutes(m = {}) {
  const s = syncSettings(m), every = s.sync_every, job = (t) => (t > 0 ? t * every : t);
  return {
    every,
    loc: s.sync_loc === LIVE ? 0 : s.sync_loc === DAILY || s.sync_loc === BUTTON ? 1440 : Math.min(s.sync_loc * every, 1440),
    locManual: s.sync_loc === BUTTON,
    cal: job(s.sync_cal), mail: job(s.sync_mail), wa: job(s.sync_wa),
  };
}

/** The mode with one sync setting changed; the older fields are kept in step, for phones that do not know the schedule. */
export function withSync(mode, key, value) {
  const next = { ...mode, ...syncSettings(mode), [key]: value };
  const t = syncMinutes(next);
  next.loc_every = t.loc;
  next.wa = t.wa < 0 ? "off" : t.wa === 0 ? "open" : t.wa <= 30 ? "30" : "60";
  return next;
}

export const duration = (min) => (min === 60 ? "hour" : min === 1440 ? "day" : min % 60 === 0 && min > 60 ? `${min / 60} hours` : `${min} min`);

/** The line under a pull-down: how often that comes to. Empty when the choice already says it. */
export function jobTime(mode, key) {
  const s = syncSettings(mode), t = s[key];
  if (t <= 0) return "";
  return `Every ${duration(Math.min(t * s.sync_every, key === "sync_loc" ? 1440 : Infinity))}`;
}

/** The one-line summary of a mode's schedule. */
export function syncSummary(mode = {}) {
  const t = syncMinutes(mode);
  const said = [["calendar", t.cal], ["email", t.mail], ["WhatsApp", t.wa]].filter(([, m]) => m > t.every);
  const same = said.length > 1 && said.every(([, m]) => m === said[0][1]);
  const extra = same ? `${said.map(([n]) => n).join(", ").replace(/, ([^,]*)$/, " and $1")} every ${duration(said[0][1])}` : said.map(([n, m]) => `${n} every ${duration(m)}`).join(", ");
  return [`Every ${duration(t.every)}`, extra].filter(Boolean).join(" · ");
}
