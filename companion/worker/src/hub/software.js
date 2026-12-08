// The "Core software" table on the parent page: one row each for the phone's system, Phone Guard and the image's own apps the phone reports.
// Pure: built from what the phone reports now (rt.state), what the release lists (latest), the queued commands and the log of results.
// Rule: `installed` always comes from what the phone reports now, never from the log. A row is "current" once nothing newer is listed.
import { reportedSystem, systemAvailable } from "./system-update.js";
import { IMAGE_APPS, imageAppsFor } from "./image-apps.js";
import { isNewer } from "./store.js";

const OWN_PACKAGE = "io.github.durkimat.phoneguard";
const JOB_STATES = ["waiting", "downloading", "installing"];
const text = (v, n) => String(v ?? "").replace(/[\u0000-\u001f\u007f]+/g, " ").trim().slice(0, n);
const pct = (v) => (Number.isInteger(v) && v >= 0 && v <= 100 ? v : -1);

/** The phone's own progress list, state.jobs: [[id, "waiting"|"downloading"|"installing", detail, pct], ...]. At most 10 kept; anything else dropped. */
export function cleanJobs(list) {
  if (!Array.isArray(list)) return [];
  return list.filter((j) => Array.isArray(j) && typeof j[0] === "string" && JOB_STATES.includes(j[1])).slice(0, 10)
    .map((j) => [j[0].slice(0, 120), j[1], text(j[2], 120), pct(j[3])]);
}

const isoDate = (sec) => new Date(sec * 1000).toLocaleDateString("en-GB", { day: "numeric", month: "long", year: "numeric", timeZone: "UTC" });
const kindFor = (key) => (key === "system" ? "sysupdate" : key === "app" ? "update" : "appupdate");

/** What the phone is doing with one queued command: {state, detail, pct} from state.jobs, else from the older reports; null when it has said nothing. */
function progressFor(cmd, rt, r) {
  const j = (Array.isArray(rt.state?.jobs) ? rt.state.jobs : []).find((x) => x[0] === cmd.id);
  if (j) return { state: j[1], detail: j[2], pct: j[3] };
  if (cmd.kind === "update") {   // Phone Guard: state.update from app 0.5.1
    const u = rt.state?.update;
    if (u && typeof u === "object" && u.job === cmd.id && ["waiting", "downloading", "installing"].includes(u.phase)) return { state: u.phase, detail: text(u.detail, 120), pct: pct(u.percent) };
  }
  if (cmd.kind === "sysupdate" && r?.status && r.status.id === cmd.id && ["waiting", "downloading", "installing", "restart"].includes(r.status.state))
    return { state: r.status.state, detail: r.status.detail, pct: r.status.pct };
  return null;
}

/** The parent page's view of the software: {phone_seen, checked, enabled, rows}. Rows are [system] [app] and the image apps, only those the phone reports. */
export function softwareView(rt, latest, commands = [], appLog = [], options = null) {
  const r = reportedSystem(rt?.state), sysAvail = systemAvailable(rt?.state, latest), imgs = imageAppsFor(rt ?? {}, latest, options);
  const items = [];
  if (r) items.push({ key: "system", name: "Phone system", installed: `${isoDate(r.build)}, security ${r.securityPatch || "unknown"}`,
    newest: sysAvail ? `${sysAvail.label}, security ${sysAvail.securityPatch}` : "", available: Boolean(sysAvail), expect: sysAvail ? `System update ${sysAvail.label}`.trim().slice(0, 60) : "" });
  const version = String(rt?.state?.version ?? "");
  if (version) {
    const newer = Boolean(latest?.version) && isNewer(latest.version, version), available = newer && Boolean(latest.url);
    items.push({ key: "app", name: "Phone Guard", installed: version, newest: available ? latest.version : "", available, expect: `Phone Guard ${latest?.version ?? ""}`.slice(0, 60),
      noChecksum: available && !latest.sha256 });
  }
  for (const a of imgs) items.push({ key: a.pkg, name: a.name, installed: a.installed, newest: a.available, available: Boolean(a.available), expect: a.available ? `${IMAGE_APPS[a.pkg].name} ${a.available}`.slice(0, 60) : "" });

  const rows = items.map((it) => {
    const kind = kindFor(it.key), pkg = it.key === "system" ? "" : it.key === "app" ? OWN_PACKAGE : it.key;
    const cmd = (commands ?? []).find((c) => c.kind === kind && (c.pkg ?? "") === pkg) ?? null;
    const p = cmd ? progressFor(cmd, rt ?? {}, r) : null;
    const restart = p?.state === "restart" || (!cmd && it.key === "system" && r?.status?.state === "restart");
    let state, detail = "", pc = null;
    if (restart) state = "restart";
    else if (!it.available) state = "current";
    else if (cmd) state = p ? p.state : "queued";
    else {
      const last = [...(appLog ?? [])].reverse().find((e) => Array.isArray(e) && e[2] === kind && e[1] === it.expect);
      if (last && last[3] === "failed") { state = "failed"; detail = text(last[4], 120); }
      else state = "available";
    }
    if (state === "available" && it.noChecksum) detail = "no checksum published yet";
    if (cmd && p && ["waiting", "downloading", "installing"].includes(p.state)) { detail = text(p.detail, 120); pc = p.pct >= 0 ? p.pct : null; }
    return { key: it.key, name: it.name, installed: it.installed, newest: it.newest, state, detail, pct: pc, job: cmd?.id ?? null, at: cmd?.at ?? null };
  });
  return { phone_seen: rt?.last_seen || null, checked: latest?.checked || null, enabled: Boolean(options?.updates_enabled), rows };
}
