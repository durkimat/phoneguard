// The Rules page's model (src/page/rules-model.js): the week's bars and their text, the mode settings and their groups, the one-line
// summaries of each group, and the tamper-protection summary. Pure (no DOM, no network), so it is tested (test/rules-model.test.mjs).
// The stored shapes are the Worker's: a day is a list of [startMinute, endMinute, modeId]; an end of 1440 (or more) is midnight.

/** Every mode setting the page can change: [label, key on the mode, kind]. kind is "bool" or the options as [value, label] pairs. */
export const MODE_ROWS = [
  ["Grey screen", "gray", "bool"], ["Home screen", "launcher", [["default", "Normal"], ["nokia", "Nokia screens"]]], ["Touchscreen works", "touch", "bool"], ["Pull-down shade works", "shade", "bool"],
  ["Sound", "sound", [["normal", "Normal"], ["vibrate", "Vibrate"], ["silent", "Silent"]]], ["WhatsApp checks", "wa", [["off", "Off"], ["open", "When opened"], ["30", "Every 30 min"], ["60", "Hourly"]]],
  ["WhatsApp app", "wa_app", [["auto", "Auto"], ["simple", "Our screens"], ["full", "Real app"]]], ["Internet radio", "radio", [["any", "Any station"], ["presets", "My list only"], ["off", "Off"]]],
  ["Radios sleep when locked", "radios_sleep", "bool"], ["Radios go off after the phone is locked", "radios_after_sec", [[30, "30 sec"], [60, "1 min"], [120, "2 min"], [300, "5 min"], [600, "10 min"]]], ["Mobile data left on the home screen", "data_widget", "bool"], ["Incoming calls allowed", "inbound", "bool"], ["Camera offered", "camera", "bool"], ["Plain wallpaper, whatever was chosen (calm cards)", "plain_wall", "bool"], ["Voice typing (microphone in text boxes)", "voice_typing", "bool"], ["Voice commands", "voice_cmds", "bool"], ["Navigate (maps and journeys; keeps the phone's location on, without changing what is reported to you)", "where_to", "bool"], ["Alarms and timer allowed (they stay silent when off)", "alarms", "bool"],
  ["Location", "location", [["off", "Off"], ["network", "Low accuracy (no GPS)"], ["gps", "GPS (best available)"]]], ["Location every", "loc_every", [[0, "Live"], [1, "1 min"], [5, "5 min"], [10, "10 min"], [15, "15 min"], [30, "30 min"], [60, "1 hour"], [240, "4 hours"], [1440, "Daily"]]],
  ["Notifications", "notes", [["show", "Listed"], ["off", "Cleared"]]], ["Locked to allowed apps", "kiosk", "bool"],
  ["Close apps once the screen has been off", "screen_off_min", [[1, "1 min"], [2, "2 min"], [5, "5 min"], [10, "10 min"], [30, "30 min"], [0, "Never"]]], ["Close idle apps after", "idle_min", [[0, "Never"], [5, "5 min"], [10, "10 min"], [30, "30 min"], [60, "1 hour"]]],
  ["Allow new apps automatically", "auto_new", "bool"],
];

/** The five groups the mode's settings are shown in. Every key in MODE_ROWS is in exactly one group (checked by the tests). */
export const MODE_GROUPS = [
  { id: "screen", title: "Screen and sound", keys: ["gray", "launcher", "touch", "shade", "sound", "plain_wall", "radio", "alarms"] },
  { id: "calls", title: "Calls and messages", keys: ["inbound", "notes", "wa", "wa_app"] },
  { id: "apps", title: "Apps", keys: ["auto_new", "kiosk", "camera", "voice_typing", "voice_cmds"] },
  { id: "battery", title: "Battery and radios", keys: ["radios_sleep", "radios_after_sec", "data_widget", "screen_off_min", "idle_min"] },
  { id: "location", title: "Location", keys: ["location", "loc_every", "where_to"] },
];

/** The row for a key (label, key, kind), or undefined. */
export const modeRow = (key) => MODE_ROWS.find((r) => r[1] === key);

/** A mode's setting as the page shows it: a bool is on unless it is auto_new (which is off unless set). */
export const modeOn = (mode = {}, key) => mode[key] ?? (key !== "auto_new");

/** The label of a stored option value ("Silent" for "silent"); the value itself when it is not an option. */
export function optionText(key, value) {
  const row = modeRow(key);
  if (!row || !Array.isArray(row[2])) return String(value);
  const o = row[2].find(([v]) => String(v) === String(value));
  return o ? o[1] : String(value);
}

const lower = (s) => String(s).toLowerCase();

/** The one-line summary of one group for a mode, e.g. "Grey screen · Silent sound · no touch". [mode] is the mode as the view gives it. */
export function groupSummary(groupId, mode = {}) {
  if (groupId === "screen") return [mode.gray ? "Grey screen" : "Colour screen", `${optionText("sound", mode.sound ?? "normal")} sound`, mode.launcher === "nokia" ? "Nokia screens" : "Normal home screen", modeOn(mode, "touch") ? null : "no touch"].filter(Boolean).join(" · ");
  if (groupId === "calls") return [modeOn(mode, "inbound") ? "Incoming calls allowed" : "Incoming calls hang up", `WhatsApp ${lower(optionText("wa", mode.wa))}`, mode.notes === "off" ? "notifications cleared" : "notifications listed"].join(" · ");
  if (groupId === "apps") { const n = (mode.allow ?? []).length; return [`${n} ${n === 1 ? "app" : "apps"} allowed`, mode.kiosk ? "locked to allowed apps" : "not locked to apps", modeOn(mode, "camera") ? null : "no camera"].filter(Boolean).join(" · "); }
  if (groupId === "battery") return [modeOn(mode, "radios_sleep") ? "Radios sleep when locked" : "Radios stay on when locked", `radios off after ${lower(optionText("radios_after_sec", mode.radios_after_sec))}`, `apps closed ${mode.screen_off_min === 0 ? "never" : `${lower(optionText("screen_off_min", mode.screen_off_min))} after the screen goes off`}`].join(" · ");
  if (groupId === "location") {
    if (!mode.location || mode.location === "off") return "Location off";
    const every = mode.loc_every === 0 ? "live" : mode.loc_every === 1440 ? "daily" : `every ${lower(optionText("loc_every", mode.loc_every))}`;
    return `${optionText("location", mode.location)} · ${every}`;
  }
  return "";
}

// The bars: a day is painted minute by minute from its blocks. A later-starting block wins where two overlap (the editor warns about
// overlaps); a gap is the base mode. Blocks are clamped to the day; an end of 1440 or more is midnight; a block that does not end after it starts is not drawn.
/** The day as runs of one mode each: [{ from, to, mode, gap }] in minutes from midnight, covering 0 to 1440 with no holes. */
export function weekRuns(blocks = [], base = "") {
  const cell = new Array(1440).fill(null);
  [...blocks].map((b, i) => ({ b, i })).sort((x, y) => (x.b[0] - y.b[0]) || (x.i - y.i)).forEach(({ b: [s, e, mode] }) => {
    const from = Math.max(0, Math.min(1440, Number(s) || 0)), to = Number(e) >= 1440 ? 1440 : Math.max(0, Number(e) || 0);
    if (!(to > from)) return;
    for (let m = from; m < to; m++) cell[m] = mode;
  });
  const runs = [];
  for (let m = 0; m < 1440; m++) {
    const gap = cell[m] == null, mode = gap ? base : cell[m], last = runs[runs.length - 1];
    if (last && last.mode === mode && last.gap === gap) last.to = m + 1;
    else runs.push({ from: m, to: m + 1, mode, gap });
  }
  return runs;
}

/** A clock time for a minute of the day ("07:30"); 1440 is shown as 24:00. */
export const clock = (min) => `${String(Math.floor(min / 60)).padStart(2, "0")}:${String(min % 60).padStart(2, "0")}`;

/** The text alternative of one day's bar: "Night 00:00 to 07:00, Day 07:00 to 08:30 ...", with the base mode's stretches marked. */
export function weekRowText(day, blocks = [], base = "", names = {}) {
  const parts = weekRuns(blocks, base).map((r) => `${names[r.mode] ?? r.mode}${r.gap ? " (base)" : ""} ${clock(r.from)} to ${clock(r.to)}`);
  return `${day}: ${parts.join(", ")}`;
}

// Stable colours: the first mode is green, a school or work mode amber, a night mode blue-violet, and the others from a palette in order.
const GREEN = "#5fae6e", AMBER = "#f0b050", VIOLET = "#8b8fd8", PALETTE = ["#4fa3c7", "#d9687a", "#9c7a4f", "#6fb7b0", "#c77dba"];
/** One colour per mode id, in the order the modes are given. */
export function modeColours(ids = []) {
  let k = 0;
  return Object.fromEntries(ids.map((id, i) => {
    const s = String(id).toLowerCase();
    return [id, i === 0 ? GREEN : /school|work/.test(s) ? AMBER : /night/.test(s) ? VIOLET : PALETTE[k++ % PALETTE.length]];
  }));
}

/** The tamper-protection summary: "Recommended settings", or how many restrictions differ from the recommended set. null means the recommended set. */
export function tamperSummary(restrictions, recommended = []) {
  if (restrictions == null) return { changed: 0, text: "Recommended settings" };
  const want = new Set(recommended), have = new Set(restrictions);
  const changed = [...want].filter((k) => !have.has(k)).length + [...have].filter((k) => !want.has(k)).length;
  return { changed, text: changed ? `${changed} changed from recommended` : "Recommended settings" };
}

/** A copy of the week with one day's blocks copied to other days (they replace what those days had). The source is not changed. */
export function copyDay(week = {}, from, toDays = []) {
  const out = Object.fromEntries(Object.entries(week).map(([k, b]) => [k, structuredClone(b)]));
  for (const d of toDays) if (String(d) !== String(from)) out[String(d)] = structuredClone(week[String(from)] ?? []);
  return out;
}
