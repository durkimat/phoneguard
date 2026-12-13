// One phone's screen. Its home (the area after the person chips) shows four tiles (mode, location, screen time, battery), a quick-action card,
// and a list of areas: Rules, Apps, Services, Software, Phone. Each tile and area opens its own page, with a back arrow; the page is in the
// URL (#devices/<did>/<area>), so browser back and reload work. Every control calls one Worker endpoint and then redraws from the server's answer.
import { h, ago, hm, toMin, left, status, section, field, select, check, companionLine, locationWarning } from "/ui.js";
import { describe, metres } from "/location-text.js";
import { locationCard } from "/location-card.js";
import { face, squarePicture } from "/face.js";
import { initials } from "/family-model.js";
import { COLOURS } from "/badge.js";
import { checkPattern } from "/timetable.js";
import { LOOK } from "/look-options.js";
import { makePkce, authorizeUrl, redirectUri } from "/spotify.js";
import { seal } from "/seal.js";
import { makeBackupKey, openBackupKey, holds } from "/backup-model.js";
import { PROVIDERS, UNSUPPORTED, providerFor } from "/providers.js";
import { followControls, textAwake, offerWake } from "/follow-controls.js";
import { parseVcards, addedOnPhone, numberKey } from "/contacts-model.js";
import { appRows, appGroups, storePackages, toggleList, overnightSettings, overnightHandles, overnightWith, pendingOf } from "/apps-model.js";
import { rulesLine, appsLine, servicesLine, softwareLine, phoneLine, todoArea, phoneStatus } from "/phone-model.js";
import { CYCLES, JOBS, syncSettings, syncMinutes, withSync, jobTime } from "/sync-model.js";
import { MODE_GROUPS, modeRow, modeOn, groupSummary, weekRuns, weekRowText, modeColours, tamperSummary, copyDay } from "/rules-model.js";

const DAYS = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"];
const RESTRICTIONS = [
  ["no_factory_reset", "Block factory reset", "From Settings. A reset from recovery mode cannot be blocked.", true], ["no_safe_boot", "Block safe mode", "", true],
  ["no_config_date_time", "Lock date and time", "Keeps the clock on network time so schedules cannot be dodged.", true], ["no_add_user", "Block adding users", "", true],
  ["no_add_managed_profile", "Block work profiles", "", true], ["no_config_vpn", "Block VPN changes", "", false], ["disallow_config_private_dns", "Block private DNS changes", "", false],
  ["no_debugging_features", "Block debugging", "Stops a computer being used to change the phone, over USB or Wi-Fi. Leave unticked while the phone is being worked on. After unticking, debugging has to be switched on again on the phone.", false],
  ["no_usb_file_transfer", "Block USB file transfer", "", false], ["no_modify_accounts", "Block adding or removing accounts", "", false], ["no_config_credentials", "Block certificate changes", "", false],
  ["no_config_mobile_networks", "Block mobile network settings", "", false], ["no_user_switch", "Block switching users", "", false],
  ["no_control_apps", "Block uninstall, force stop and clear data", "For every app, which also stops you doing it on the phone.", false],
  ["no_install_unknown_sources", "Block installing apps from unknown sources", "", false],
];
const RECOMMENDED = RESTRICTIONS.filter((r) => r[3]).map((r) => r[0]);   // the set "Back to the recommended set" returns to
const OWN_PACKAGE = "io.github.durkimat.phoneguard";
const SOFT_BUSY = new Set(["queued", "waiting", "downloading", "installing", "restart"]);
const NOTHING = /no update ready|no system update/;   // refused because nothing is listed for this phone: show the fresh state, not an error
const LOG_UPDATE = ["update", "appupdate", "sysupdate"];
const closedSet = new Set();   // sections the parent closed stay closed after a redraw (everything else is open)
let coreTimer = 0;   // the one timer that refreshes Core software while something is under way (see refreshCore)
let appFilter = "all";   // the Apps page's filter chip ("all" or a mode), kept while the parent is in the app
let ruleModeSel = "";   // the mode whose settings the Rules page lists (its chip)
let messageOpen = false;   // the "Send message" form is open on the home screen
let askNote = null;   // { did, text }: the "Asked..." line after a ring or message, until the next one
const ASK_KINDS = ["ring", "message"];   // the phone asks, queued like apps: shown in the Core software list, not as installs
const RING_ASKED = "Asked. The phone rings at its next check-in (usually within a few minutes).";
const MESSAGE_ASKED = "Asked. The phone shows the message at its next check-in (usually within a few minutes).";
let trackChoosing = false;   // the "Track now" choice of minutes is open (see followControls)
const colourOf = (s) => COLOURS[[...String(s)].reduce((a, c) => a + c.charCodeAt(0), 0) % COLOURS.length];
export const AREAS = { mode: "Mode now", location: "Location", screen: "Screen time", battery: "Battery", rules: "Rules", apps: "Apps", services: "Services", software: "Software", phone: "Phone" };

export async function phoneScreen(ctx, did, area = "") {
  const { api, go, app } = ctx;
  const v = await api(`/devices/${did}/view`), all = await api("/devices"), fam = await api("/options");
  const modeIds = Object.keys(v.modes), mname = (id) => v.modes[id]?.name ?? id;
  const [top, ...restParts] = String(area).split("/"), sub = restParts.join("/");
  // Redrawing rebuilds the page, which would jump back to the top: keep the page and inner scroll boxes where they were.
  const redraw = async () => {
    const y = window.scrollY, boxes = [...app.querySelectorAll(".scroll")].map((e) => [e.scrollTop, e.scrollLeft]);
    await phoneScreen(ctx, did, area);
    app.querySelectorAll(".scroll").forEach((e, i) => { if (boxes[i]) { e.scrollTop = boxes[i][0]; e.scrollLeft = boxes[i][1]; } });
    window.scrollTo(0, y);
  };
  const act = async (subp, body, st, ok = "Saved.") => { st?.("mut", "Saving..."); try { const r = await api(`/devices/${did}${subp}`, "POST", body); if (st) st("ok", ok); return r; } catch (e) { st?.("bad", e.message); throw e; } };
  const patchChild = (patch, st, ok) => act("/child", { patch }, st, ok).then(redraw, () => {});
  const sec = (title, ...kids) => { const el = section(title, !closedSet.has(title), ...kids); el.addEventListener("toggle", () => (el.open ? closedSet.delete(title) : closedSet.add(title))); return el; };
  const lbl = (pkg) => v.labels[pkg] ?? v.apps.find((a) => a.pkg === pkg)?.label ?? pkg;
  // a home-screen area, or a page inside one (the URL records it)
  const to = (a) => go("devices", did, a);
  // the switches that apply to every phone live in Settings: here a muted line says so, with a link
  const toSettings = (text) => h("p", { class: "mut" }, text, " ", h("a", { href: "#settings", on: { click: (e) => { e.preventDefault(); go("settings"); } } }, "Set for all phones in Settings"));
  const pageHead = (title, back) => h("div", { class: "subhead" }, h("button", { class: "back", "aria-label": "Back", on: { click: () => to(back) } }, "‹"), h("h2", {}, `${v.name} · ${title}`));
  const areaRow = (title, line, a) => h("div", { class: "arow", role: "button", tabindex: "0", on: { click: () => to(a), keydown: (e) => { if (e.key === "Enter") to(a); } } },
    h("div", { class: "pbody" }, h("strong", {}, title), h("div", { class: "mut" }, line)), h("span", { class: "chev", "aria-hidden": "true" }, "›"));

  // ---- the phone's status at a glance (the home screen's tiles) -------------------------------------------------------------------
  const st0 = v.device.state ?? {}, fix = v.device.fix, pw = v.power ?? {};
  const hmin = (sec_) => (sec_ >= 3600 ? `${Math.floor(sec_ / 3600)} h ${Math.round((sec_ % 3600) / 60)} min` : `${Math.max(1, Math.round(sec_ / 60))} min`);
  let todayKey = ""; try { todayKey = new Date().toLocaleDateString("en-CA", { timeZone: v.tz || undefined }); } catch { todayKey = new Date().toLocaleDateString("en-CA"); }
  const dataGb = (b) => (b >= 1e9 ? `${Math.round(b / 1e8) / 10} GB` : `${Math.round(b / 1e6)} MB`), dataLeft = (d) => dataGb(Math.max(0, d.allowance - d.used));
  const todaySec = Object.values(v.usage?.[todayKey] ?? {}).reduce((x, y) => x + y, 0);
  const tileEl = (label, value, sub, cls, a) => h("div", { class: "tile tap", role: "button", tabindex: "0", title: "Open " + label.toLowerCase(), on: { click: () => to(a), keydown: (e) => { if (e.key === "Enter") to(a); } } },
    h("div", { class: "mut" }, label), h("div", { class: "tv " + cls }, value), sub ? h("div", { class: "mut" }, sub) : null);
  const mapLink = (f) => h("a", { href: `https://www.openstreetmap.org/?mlat=${f[1]}&mlon=${f[2]}#map=16/${f[1]}/${f[2]}`, target: "_blank", rel: "noopener noreferrer", on: { click: (e) => e.stopPropagation() } }, "Open the map");
  const late = v.location_alert ?? null;
  const locNow = v.modes[v.mode_now]?.location, wantsLocation = locNow === "gps" || locNow === "network";
  const locEvery = Math.max(syncMinutes(v.modes[v.mode_now]).loc, syncMinutes(v.modes[v.mode_now]).every);
  const here = describe({ fix, tries: v.device.tries, lastSeen: v.device.last_seen, expected: wantsLocation, every: locEvery });
  const tiles = h("div", { class: "tiles" },
    tileEl("Mode now", mname(v.mode_now), v.override ? "forced, ignoring the timetable" : v.boost ? `boost for ${left(v.boost.until)} more` : "following the timetable", v.override ? "bad" : v.boost ? "ok" : "", "mode"),
    tileEl("Location", here.short, fix ? ["within ", metres(fix[3]), fix[3] > 100 ? " (approximate). " : ". ", mapLink(fix)] : wantsLocation ? "Map and history" : "Switch on in Rules, Mode settings", here.level === "bad" || late ? "bad" : "", "location"),
    tileEl("Screen time", todaySec ? hmin(todaySec) : "none yet", "as reported by the phone", "", "screen"),
    tileEl("Battery", st0.battery != null ? `${st0.battery}%` : "unknown", pw.plugged ? "charging" : pw.hours_left ? `about ${pw.hours_left} h left` : "", st0.battery != null && st0.battery <= 15 && !pw.plugged ? "bad" : "", "battery"));
  // the rest of what the header used to show, as one muted line
  const quotaUsed = v.quota && (v.quota.voice.used || v.quota.geo.used || v.quota.tile.used);
  const ps = phoneStatus(st0), net = ps.net === "wifi" ? "on Wi-Fi" : ps.net === "mobile" ? "on mobile data" : ps.net === "none" ? "no connection" : null;
  const facts = h("p", { class: "mut small facts" }, [
    `Last seen ${v.active_at && Date.now() - v.active_at < 150_000 ? "in use now" : ago(v.device.last_seen)}`,
    ps.charging ? "charging" : null,
    net,
    v.device.version ? `Phone Guard ${v.device.version}${st0.owner === false ? ", not managed" : ""}` : null,
    st0.data?.allowance > 0 ? `Mobile data ${dataLeft(st0.data)} left (${dataGb(st0.data.used)} of ${dataGb(st0.data.allowance)} used)` : null,
    quotaUsed ? `Voice and maps today: ${v.quota.voice.used} of ${v.quota.voice.cap} voice, ${v.quota.geo.used} of ${v.quota.geo.cap} searches and journeys, ${v.quota.tile.used} of ${v.quota.tile.cap} map pictures (resets at 00:00 UTC)` : null,
    `WhatsApp ${st0.wa?.linked ? "linked" : "not linked (set up under Services)"}`].filter(Boolean).join(" · "));
  const alertEl = late ? h("p", { class: "alert", role: "status" }, h("strong", {}, "Location is not arriving. "), locationWarning(late, v.device.version, mname(late.mode))) : null;

  // ---- quick actions: +15 min of Day (or cancel the boost that is running), and Track now --------------------------------------
  const stQ = status(), quickMode = modeIds.includes("day") ? "day" : modeIds[0];
  const quick = () => {
    const fc = followControls({ api, did, name: v.name, follow: v.follow, lastSeen: v.device.last_seen, version: v.device.version, choosing: trackChoosing, setChoosing: (on) => (trackChoosing = on), changed: redraw });
    return h("div", { class: "card quick" }, h("div", { class: "row" },
      v.boost ? h("button", { on: { click: () => act("/boost/cancel", {}, stQ, "Boost cancelled.").then(redraw, () => {}) } }, "Cancel boost")
        : h("button", { on: { click: () => act("/boost", { mode: quickMode, minutes: 15 }, stQ, "Boost set.").then(redraw, () => {}) } }, `+15 min of ${mname(quickMode)}`),
      ...fc.buttons), fc.status, stQ.el,
      // ring the phone, or send it a message: asked now, delivered at its next check-in; the jobs list shows what became of it
      h("div", { class: "row" },
        h("button", { on: { click: () => { if (confirm(`Make ${v.name}'s phone ring loudly for a minute, even if it is on silent?`)) ask("/ring", {}, RING_ASKED); } } }, "Ring phone"),
        h("button", { on: { click: () => { messageOpen = !messageOpen; redraw(); } } }, messageOpen ? "Close message" : "Send message"),
        v.wake?.number ? h("button", { on: { click: () => textAwake({ api, did, name: v.name }).catch((e) => stAsk("bad", e.message)) } }, "Wake by text") : null),
      messageOpen ? messageForm() : null,
      askNote && askNote.did === did ? h("p", { class: "ok", role: "status" }, askNote.text) : null, stAsk.el);
  };
  const stAsk = status();
  // sends a ring or message; on success the home screen redraws with the "Asked" line, on a problem the reason shows here
  const ask = (subp, body, okText) => act(`${subp}`, body, stAsk, okText).then(async (r) => { askNote = { did, text: okText }; messageOpen = false; redraw(); await offerWake({ api, did, name: v.name, wake: r?.wake, what: "a quick answer" }).catch((e) => stAsk("bad", e.message)); }, () => {});
  const messageForm = () => {
    const text = h("input", { type: "text", maxlength: "200", placeholder: "Up to 200 characters", "aria-label": `Message for ${v.name}`, autocomplete: "off" });
    const send = (e) => { e.preventDefault(); const t = text.value.trim(); if (!t) return stAsk("bad", "Write a message first."); ask("/message", { text: t }, MESSAGE_ASKED); };
    return h("form", { class: "row", on: { submit: send } }, text, h("button", { type: "submit", class: "pri" }, "Send"),
      h("button", { type: "button", on: { click: () => { messageOpen = false; redraw(); } } }, "Cancel"));
  };

  // ---- the home screen's area list: one line each --------------------------------------------------------------------------------
  const areas = h("div", { class: "card alist" },
    areaRow("Rules", rulesLine(v.week, mname(v.base)), "rules"),
    areaRow("Apps", appsLine(v.apps.length, pendingOf(v).length), "apps"),
    areaRow("Services", servicesLine({ whatsappLinked: !!st0.wa?.linked, email: !!v.email, calendars: v.calendars?.length ?? 0 }), "services"),
    areaRow("Software", softwareLine(v.software?.rows ?? []), "software"),
    areaRow("Phone", phoneLine({ lockSet: !!v.lock?.phone?.set, timeLocal: !!v.time_local }), "phone"));

  // ---- Mode now: override, boost, holiday -------------------------------------------------------------------------------------
  const stOv = status(), stBoost = status();
  const ovSel = select([["auto", "Follow the timetable"], ...modeIds.map((m) => [m, `Force ${mname(m)}`])], v.override ?? "auto", async (val) => { await act("/override", { mode: val }, stOv, val === "auto" ? "Back to the timetable." : `Forced to ${mname(val)}.`).then(redraw, () => {}); });
  let bMode = modeIds.includes("day") ? "day" : modeIds[0];
  const boostSel = select(modeIds.map((m) => [m, mname(m)]), bMode, (x) => (bMode = x));
  const bBtn = (min, text) => h("button", { on: { click: () => act("/boost", { mode: bMode, minutes: min }, stBoost, "Boost set.").then(redraw, () => {}) } }, text);
  const holidayLine = h("p", { class: "mut" }, "Holiday: ", v.holiday?.from && v.holiday?.until ? `${v.holiday.from} to ${v.holiday.until}` : "none set", " ", h("a", { href: "#devices", on: { click: (e) => { e.preventDefault(); to("rules/holiday"); } } }, "Change in Rules"));
  const right = sec("Right now",
    field("Mode", ovSel, "Forcing a mode stays until you choose the timetable again."), stOv.el,
    h("div", { class: "fld" }, h("span", {}, "Boost", h("small", {}, "Give a mode for a while, then return to the timetable. Pressing again adds time, up to 3 hours.")), h("div", { class: "row" }, boostSel, bBtn(15, "+15 min"), bBtn(30, "+30 min"), bBtn(60, "+1 hour"), v.boost ? h("button", { on: { click: () => act("/boost/cancel", {}, stBoost, "Boost cancelled.").then(redraw, () => {}) } }, "Cancel boost") : null)), stBoost.el,
    holidayLine);

  // ---- Rules: the week (a bar per day; tap one to change it), base and time zone, holiday, what each mode does, tamper protection -----
  const colours = modeColours(modeIds), mnames = Object.fromEntries(modeIds.map((m) => [m, mname(m)]));
  const weekFull = () => Object.fromEntries(DAYS.map((_, i) => [String(i + 1), structuredClone(v.week[String(i + 1)] ?? [])]));
  const weekRows = h("div", { class: "wk" }, DAYS.map((name, i) => { const id = String(i + 1), blocks = v.week[id] ?? [];
    return h("button", { class: "wrow", "aria-label": weekRowText(name, blocks, v.base, mnames), title: `Change ${name}`, on: { click: () => to(`rules/day/${id}`) } },
      h("span", { class: "wday", "aria-hidden": "true" }, name.slice(0, 3)),
      h("span", { class: "wbar", "aria-hidden": "true" }, weekRuns(blocks, v.base).map((r) => h("i", { class: r.gap ? "wseg gap" : "wseg", style: `left:${(r.from / 1440) * 100}%;width:${((r.to - r.from) / 1440) * 100}%;background:${colours[r.mode] ?? "#888"}` })))); }));
  const legend = h("div", { class: "wlegend", "aria-hidden": "true" }, modeIds.map((m) => h("span", {}, h("i", { class: "sw", style: `background:${colours[m]}` }), mname(m))));
  const weekCard = h("div", { class: "card" }, h("strong", {}, "The week"), weekRows, legend, h("p", { class: "mut small" }, `Tap a day to change it. Times are in ${v.tz}. A gap uses the base mode.`));
  const stBase = status(), baseSel = select(modeIds.map((m) => [m, mname(m)]), v.base, () => {}), tz = h("input", { value: v.tz, "aria-label": "Time zone" });
  // folded: set once, rarely changed
  const baseCard = h("details", { class: "card" }, h("summary", {}, `Base mode and time zone: ${baseSel.selectedOptions[0]?.textContent ?? baseSel.value} · ${tz.value}`), field("Base mode", baseSel, "Used where no block covers the time."), field("Time zone", tz, "For example Europe/London"),
    h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => patchChild({ week: weekFull(), base: baseSel.value, tz: tz.value.trim() }, stBase, "Saved. The phone picks it up at its next check-in.") } }, "Save base and time zone")), stBase.el);
  const holidayText = v.holiday?.from && v.holiday?.until ? `${v.holiday.from} to ${v.holiday.until}` : "None set";
  const ruleMode = modeIds.includes(ruleModeSel) ? ruleModeSel : modeIds.includes("day") ? "day" : modeIds[0];
  const modeChips = h("div", { class: "chips", role: "group", "aria-label": "Mode" }, modeIds.map((m) => h("button", { class: `chip${ruleMode === m ? " on" : ""}`, "aria-pressed": String(ruleMode === m), on: { click: () => { ruleModeSel = m; redraw(); } } }, mname(m))));
  const rulesHome = () => [pageHead(AREAS.rules, ""), weekCard, baseCard,
    h("div", { class: "card alist" }, areaRow("Holiday", holidayText, "rules/holiday")),
    h("h2", {}, "What each mode does"), modeChips,
    h("div", { class: "card alist" }, MODE_GROUPS.map((g) => areaRow(g.title, groupSummary(g.id, v.modes[ruleMode]), `rules/mode/${ruleMode}/${g.id}`))),
    h("h2", {}, "More"), h("div", { class: "card alist" }, areaRow("Tamper protection", tamperSummary(v.restrictions, RECOMMENDED).text, "rules/tamper"))];

  // one day: its blocks, copy to other days, Save (the whole week is sent, as the timetable always was)
  const dayPage = (id) => {
    const name = DAYS[Number(id) - 1], st = status(), box = h("div", {}), others = DAYS.map((d, i) => [String(i + 1), d]).filter(([k]) => k !== id), pick = Object.fromEntries(others.map(([k]) => [k, false]));
    let draft = weekFull();
    const blockRow = (b, bi) => h("div", { class: "row" },
      h("input", { type: "time", value: hm(b[0]), "aria-label": name + " start", on: { change: (e) => { const t = toMin(e.target.value); if (Number.isFinite(t)) b[0] = t; } } }), "to",
      h("input", { type: "time", value: hm(b[1] >= 1440 ? 1439 : b[1]), "aria-label": name + " end", on: { change: (e) => { const t = toMin(e.target.value); if (Number.isFinite(t)) b[1] = t; } } }),
      select(modeIds.map((m) => [m, mname(m)]), b[2], (x) => (b[2] = x), { "aria-label": name + " mode" }),
      h("button", { "aria-label": "Remove block", on: { click: () => { draft[id].splice(bi, 1); drawBlocks(); } } }, "Remove"));
    const drawBlocks = () => box.replaceChildren(...(draft[id].length ? draft[id].map(blockRow) : [h("p", { class: "mut" }, "No blocks: the base mode is used all day.")]),
      h("div", { class: "row" }, h("button", { on: { click: () => { draft[id].push([0, 60, modeIds[0]]); drawBlocks(); } } }, "Add block")));
    drawBlocks();
    const copied = (list) => `Copied to ${list.map((k) => DAYS[Number(k) - 1].slice(0, 3)).join(", ")}. Save to keep it.`;
    const copyCard = h("div", { class: "card" }, h("strong", {}, "Copy to..."), h("p", { class: "mut" }, "Copying replaces the blocks of the days you tick. Save to keep it."),
      h("div", { class: "row" }, others.map(([k, d]) => h("label", {}, check(false, (c) => (pick[k] = c)), " " + d.slice(0, 3)))),
      h("div", { class: "row" }, h("button", { on: { click: () => { const list = Object.keys(pick).filter((k) => pick[k]); if (!list.length) return st("bad", "Tick the days to copy to."); draft = copyDay(draft, id, list); st("mut", copied(list)); drawBlocks(); } } }, "Copy to the ticked days"),
        id === "1" ? h("button", { on: { click: () => { draft = copyDay(draft, id, ["2", "3", "4", "5"]); st("mut", copied(["2", "3", "4", "5"])); drawBlocks(); } } }, "Copy to Tue to Fri") : null));
    return [pageHead(name, "rules"), h("div", { class: "card" }, h("p", { class: "mut" }, `Times are in ${v.tz}. A gap uses the base mode.`), box), copyCard,
      h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => { const days = Object.fromEntries(Object.entries(draft).filter(([, b]) => b.length)), problems = checkPattern({ tz: v.tz, days }, v.modes); if (problems.length) return st("bad", "Please fix the timetable", problems); patchChild({ week: draft, base: v.base, tz: v.tz }, st, "Saved. The phone picks it up at its next check-in."); } } }, "Save")), st.el];
  };

  // one mode's settings in one group: each control saves at once, sending the mode's whole settings with only that key changed (as the table did)
  // the Sync section: the mode's one cycle, and which turn each job takes
  const syncPage = (m) => {
    const mode = v.modes[m], stS = status(), now = syncSettings(mode);
    const save = (key, val) => { const modes = structuredClone(v.modes); modes[m] = withSync(modes[m], key, val); patchChild({ modes }, stS, "Saved."); };
    const pick = (key, label, options, note) => h("label", { class: "fld" }, h("span", {}, label), select(options, now[key], (x) => save(key, Number(x)), { "aria-label": `${label} in ${mnames[m]}`, disabled: key === "sync_loc" && (mode.location ?? "off") === "off" ? true : null }), note ? h("small", { class: "mut" }, note) : null);
    return [pageHead(`${mnames[m]}: Sync`, "rules"), h("div", { class: "card" }, pick("sync_every", "Sync every", CYCLES), h("p", {}, "Settings and rules: every sync"),
      JOBS.map((j) => pick(j.key, j.label, j.options, j.key === "sync_loc" && (mode.location ?? "off") === "off" ? "Location is off in this mode" : jobTime(mode, j.key) || null))), stS.el];
  };

  const modeGroupPage = (m, g) => {
    if (g === "sync") return syncPage(m);
    const grp = MODE_GROUPS.find((x) => x.id === g), mode = v.modes[m], stG = status();
    const setMode = (key, val) => { const modes = structuredClone(v.modes); modes[m][key] = val; patchChild({ modes }, stG, "Saved."); };
    const controls = grp.keys.map((key) => { const [label, , kind] = modeRow(key);
      if (kind === "bool") return h("label", { class: "fld chk" }, check(modeOn(mode, key), (c) => setMode(key, c), { "aria-label": `${label} in ${mnames[m]}` }), h("span", {}, label));
      const ctl = select(kind, mode[key] ?? kind[0][0], (x) => setMode(key, typeof kind[0][0] === "number" ? Number(x) : x), { "aria-label": `${label} in ${mnames[m]}`, disabled: key === "loc_every" && (mode.location ?? "off") === "off" ? true : null });
      return field(label, ctl); });
    const note = g === "calls" ? h("p", { class: "mut" }, "Silent is total silence. Untick incoming calls and the phone hangs up on every call in that mode.")
      : g === "apps" ? h("p", { class: "mut" }, "Which apps are allowed in this mode is on the Apps page. ", h("a", { href: "#devices", on: { click: (e) => { e.preventDefault(); to("apps"); } } }, "Open Apps")) : null;
    return [pageHead(`${mnames[m]}: ${grp.title}`, "rules"), h("div", { class: "card" }, controls, note), stG.el];
  };

  // Holiday and the tamper protection: pages of their own, opened from the Rules page (and the link on Mode now)
  const holidayPage = () => {
    const from = h("input", { type: "date", value: v.holiday?.from ?? "", "aria-label": "Holiday from" }), until = h("input", { type: "date", value: v.holiday?.until ?? "", "aria-label": "Holiday until" }), stHol = status();
    return [pageHead("Holiday", "rules"), h("div", { class: "card" }, h("p", { class: "mut" }, "School/work becomes Day on these dates, including the end date."), h("div", { class: "row" }, from, "to", until),
      h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => act("/holiday", { from: from.value, until: until.value }, stHol, "Holiday saved.").then(redraw, () => {}) } }, "Save"),
        v.holiday ? h("button", { on: { click: () => act("/holiday", {}, stHol, "Holiday cleared.").then(redraw, () => {}) } }, "Clear") : null), stHol.el)];
  };
  const tamperPage = () => {
    const rOn = new Set(v.restrictions == null ? RECOMMENDED : v.restrictions), stR = status();
    return [pageHead("Tamper protection", "rules"), h("p", { class: "mut" }, "These stop your child undoing the controls on the phone. The recommended settings are the ones most families keep."),
      h("div", { class: "card" }, RESTRICTIONS.map(([key, label, hint]) => h("label", { class: "fld chk" }, check(rOn.has(key), (c) => (c ? rOn.add(key) : rOn.delete(key))), h("span", {}, label, hint ? h("small", {}, hint) : null)))),
      h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => patchChild({ restrictions: [...rOn].sort() }, stR, "Saved.") } }, "Save restrictions"), h("button", { disabled: v.restrictions == null, on: { click: () => patchChild({ restrictions: null }, stR, "Back to the recommended set.") } }, "Back to the recommended set")), stR.el];
  };
  const rulesContent = () => {
    const [kind, a, b] = sub.split("/");
    if (kind === "day" && /^[1-7]$/.test(a ?? "")) return dayPage(a);
    if (kind === "mode" && modeIds.includes(a) && MODE_GROUPS.some((x) => x.id === b)) return modeGroupPage(a, b);
    if (kind === "holiday") return holidayPage();
    if (kind === "tamper") return tamperPage();
    return rulesHome();
  };

  // ---- Services: WhatsApp, Spotify (sign-in), email, calendars, radio, weather -------------------------------------------------
  const w = v.whatsapp, stW = status(), wAll = check(w.all, () => {}), wList = h("textarea", { rows: "4", "aria-label": "Allowed WhatsApp people and groups" }, (w.allowed ?? []).filter((x) => w.who !== "group" || !String(x).startsWith("g:")).join("\n")), wMin = h("input", { type: "number", min: 1, max: 60, value: w.perMinute, "aria-label": "Per minute" }), wDay = h("input", { type: "number", min: 1, max: 2000, value: w.perDay, "aria-label": "Per day" });
  const wWho = w.who ?? (w.all ? "all" : "people"), wSetup = { v: w.setup ?? "smartphone", who: wWho }, wGroups = h("textarea", { rows: "3", "aria-label": "WhatsApp group names" }, (w.groups ?? []).join("\n")), wTag = check(w.tag_sent ?? (wWho === "group" && (w.setup ?? "smartphone") === "smartphone"), () => {});
  const waState = v.device.state?.wa, stS = status(), stI = status();
  const setupWin = (patch, ok) => act("/child", { patch: { wa_setup: patch } }, stS, ok).then(redraw, () => {});
  const allowedNow = (v.wa_setup?.allowed_until ?? 0) > Date.now();
  const simBox = h("div", {}, h("p", { class: "mut" }, "The phone gets the official WhatsApp, registered on its own SIM number. Phone Guard then links to it, hides it and keeps it quiet. Nothing is registered until a person on the phone starts the setup. The app itself is put on the phone under Apps, Add apps."),
    allowedNow ? h("p", { class: "ok" }, waState?.setup?.active ? "Setup is running on the phone" + (waState.setup.until ? ", " + left(waState.setup.until) + " left" : "") + "." : "Setup is allowed for 24 hours. On the phone: Settings, WhatsApp, Set up, then Start.") : h("p", { class: "mut" }, "Setup is not allowed on the phone yet."),
    h("div", { class: "row" }, allowedNow ? h("button", { on: { click: () => setupWin({ allow: false }, "Setup is no longer allowed.") } }, "Cancel") : h("button", { class: "pri", on: { click: () => setupWin({ allow: true }, "Setup is allowed for 24 hours.") } }, "Allow setup on the phone"),
      waState?.setup?.active ? [h("button", { on: { click: () => setupWin({ extend: true }, "Added 15 minutes.") } }, "Add 15 minutes"), h("button", { on: { click: () => setupWin({ end: true }, "Ending the setup.") } }, "End now")] : null), stS.el);
  const whoSel = select([["group", "Groups only"], ["people", "People and groups I choose"], ["all", "Everyone"]], wWho, (x) => (wSetup.who = x)), setupSel = select([["smartphone", "A smartphone I link it to"], ["sim", "The phone's own SIM number"]], wSetup.v, (x) => (wSetup.v = x));
  const whatsapp = sec("WhatsApp", h("p", { class: waState?.linked ? "ok" : "mut" }, waState ? (waState.linked ? "Linked to WhatsApp" : "Not linked to WhatsApp yet") : "Link status appears after the phone's next check-in.", " ", h("a", { href: "/guide#whatsapp", target: "_blank", rel: "noopener noreferrer" }, "How to link")),
    field("How the phone gets WhatsApp", setupSel, "Save, then pick the SIM number to see its setup steps."), (w.setup ?? "smartphone") === "sim" ? simBox : null,
    field("Who the phone talks to", whoSel, "Groups only: you make one or more WhatsApp groups and are a member of each. Everything in those groups shows on the phone and nothing else does. No individual people. Stricter limits unless you change them."),
    field("Groups (one name per line)", wGroups, "Used for Groups only."),
    h("label", { class: "fld chk" }, wTag, h("span", {}, "Put the child's name in front of what the phone sends", h("small", {}, "So the group can tell who wrote it. Needed when the phone sends as you."))),
    field("People and groups (one per line)", wList, "Used for People and groups. A phone number with country code and no plus (447700900111), or g: and a group's name (g:Family)."), h("div", { class: "row" }, "Send at most", wMin, "a minute and", wDay, "a day"),
    h("button", { class: "pri", on: { click: () => { if (wSetup.who === "group" && !wGroups.value.split("\n").some((x) => x.trim())) return stW("bad", "Add at least one group name."); if ((w.setup ?? "smartphone") !== "sim" && wSetup.v === "sim" && waState?.linked && prompt("Moving WhatsApp to the phone's own SIM number logs the other phone out of this WhatsApp. Type SWITCH to go ahead.") !== "SWITCH") return stW("bad", "Not changed."); patchChild({ whatsapp: { setup: wSetup.v, who: wSetup.who, all: wSetup.who === "all", groups: wGroups.value.split("\n"), tag_sent: wTag.checked, allowed: wList.value.split("\n"), perMinute: Number(wMin.value), perDay: Number(wDay.value) } }, stW, "Saved."); } } }, "Save WhatsApp settings"), stW.el, h("p", { class: "mut" }, "Messages stay on the phone. This page never sees them."),
    (w.setup ?? "smartphone") === "sim" ? h("div", { class: "row" }, h("button", { on: { click: () => { if (confirm("Remove WhatsApp from the phone? First, on the phone: Settings, WhatsApp, Remove WhatsApp, which unlinks it and deletes the account inside WhatsApp (needs setup allowed above). This then uninstalls the app.")) act("/apps/command", { kind: "remove", pkg: "com.whatsapp" }, stI, "Asked the phone to remove WhatsApp.").then(redraw, () => {}); } } }, "Remove WhatsApp from the phone")) : null);
  const stRad = status(), radio = h("textarea", { rows: "6", placeholder: "Heart | https://media-ice.musicradio.com/HeartUKMP3", "aria-label": "Radio stations" }, (v.radio_stations ?? []).map((x) => `${x.name} | ${x.url}`).join("\n"));
  const radioSec = sec("Radio stations", h("p", { class: "mut" }, "One per line: Name | https://stream-address. The first nine are the phone's number keys. Leave empty for the built-in UK list."), radio,
    h("button", { class: "pri", on: { click: () => patchChild({ radio_stations: radio.value.split("\n").map((l) => l.trim()).filter(Boolean).map((l) => { const [n, ...u] = l.split("|"); return { name: (n ?? "").trim(), url: u.join("|").trim() }; }) }, stRad, "Saved.") } }, "Save radio stations"), stRad.el);

  const stSp = status(), cid = h("input", { value: fam.spotify_client_id ?? "", placeholder: "Client ID (32 characters)", "aria-label": "Spotify Client ID", autocomplete: "off" });
  const sp = v.spotify;
  const spotify = sec("Spotify", h("p", { class: sp.connected ? "ok" : "mut" }, sp.connected ? "Signed in: connected" : "Not connected yet"),
    h("p", { class: "mut" }, "The Spotify app itself is put on the phone under Apps, Add apps."),
    toSettings(`Put on by itself once Spotify is connected: ${sp.auto ? "on" : "off"}.`),
    h("p", { class: "mut" }, "Spotify then needs one sign-in on the phone itself with your Premium account (touchscreen, once)."),
    h("ol", { class: "mut" }, h("li", {}, "Go to developer.spotify.com/dashboard (sign in with your Premium account) and create an app."), h("li", {}, "Redirect URI: ", h("code", {}, redirectUri(location.origin))), h("li", {}, "Tick Web API. Under User management add the email of every Spotify account that will be used."), h("li", {}, "Copy the app's Client ID here:")),
    h("div", { class: "row" }, cid, h("button", { class: "pri", on: { click: async () => {
      const clientId = cid.value.trim(); if (!/^[0-9a-f]{32}$/i.test(clientId)) return stSp("bad", "That does not look like a Client ID: it is 32 letters and numbers.");
      try { await api("/options", "POST", { spotify_client_id: clientId }); const { verifier, challenge } = await makePkce(), state = crypto.randomUUID(); sessionStorage.setItem("pgSpotify", JSON.stringify({ verifier, state, clientId: clientId.toLowerCase(), did })); location.href = authorizeUrl({ clientId: clientId.toLowerCase(), origin: location.origin, challenge, state }); } catch (e) { stSp("bad", e.message); } } } }, "Connect Spotify"),
      v.spotify.connected ? h("button", { on: { click: () => act("/secret", { name: "spotify.refresh", sealed: null }, stSp, "Spotify removed from this phone.").then(redraw, () => {}) } }, "Disconnect") : null), stSp.el);

  const histSec = sec("Location history", h("p", { class: "mut" }, "See where the phone has been and play a day back on a map: quiet stretches (school, home) play fast and journeys play slowly. Location must be switched on in Mode settings."), h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => ctx.track(did, v.name, v.tz, app) } }, "Open the map and playback")));

  const lat = h("input", { type: "number", step: "0.001", value: v.location?.lat ?? "", placeholder: "51.750", "aria-label": "Latitude" }), lon = h("input", { type: "number", step: "0.001", value: v.location?.lon ?? "", placeholder: "-0.340", "aria-label": "Longitude" }), stLoc = status();
  // ---- email and calendars ----------------------------------------------------------------------------------------------------
  const stMail = status(), mailState = v.device.state?.mail, E = v.email;
  const mAddr = h("input", { type: "email", value: E?.address ?? "", placeholder: "name@gmail.com", autocomplete: "off", "aria-label": "Email address" }), mPw = h("input", { type: "password", placeholder: v.email_password_set ? "Password set (type a new one to replace it)" : "App password", autocomplete: "off", "aria-label": "App password" });
  const mUser = h("input", { value: E && E.user !== E.address ? E.user : "", placeholder: "Same as the address" }), mIh = h("input", { value: E?.imap.host ?? "", placeholder: "imap.example.com" }), mIp = h("input", { type: "number", value: E?.imap.port ?? 993 }), mIs = select([["ssl", "SSL/TLS"], ["starttls", "STARTTLS"]], E?.imap.security ?? "ssl", () => {});
  const mSh = h("input", { value: E?.smtp.host ?? "", placeholder: "smtp.example.com" }), mSp = h("input", { type: "number", value: E?.smtp.port ?? 465 }), mSs = select([["ssl", "SSL/TLS"], ["starttls", "STARTTLS"]], E?.smtp.security ?? "ssl", () => {});
  const mGuide = h("div", {}), fillFor = () => { const p = providerFor(mAddr.value.trim()), bad = UNSUPPORTED.find((u) => u.match.test(mAddr.value.trim())); mGuide.replaceChildren(); if (bad) { mGuide.append(h("p", { class: "bad" }, bad.why)); return; } if (!p) return; mIh.value = p.imap.host; mIp.value = p.imap.port; mIs.value = p.imap.security; mSh.value = p.smtp.host; mSp.value = p.smtp.port; mSs.value = p.smtp.security; mGuide.append(h("p", { class: "mut" }, `${p.name}: `, h("a", { href: p.passwordHelp.url, target: "_blank", rel: "noopener noreferrer" }, p.passwordHelp.label), ". ", p.passwordHelp.steps[0])); };
  mAddr.addEventListener("input", fillFor);
  const saveMail = async () => {
    try {
      const address = mAddr.value.trim(); if (!address) return stMail("bad", "Enter the email address.");
      const email = { address, user: mUser.value.trim() || address, imap: { host: mIh.value.trim(), port: Number(mIp.value), security: mIs.value }, smtp: { host: mSh.value.trim(), port: Number(mSp.value), security: mSs.value } };
      let sealedPassword; if (mPw.value) { const { encKey } = await api(`/devices/${did}/enckey`); sealedPassword = await seal({ recipientSpki: encKey, did, name: "email.password", plaintext: /@(gmail|googlemail)\.com$/i.test(address) ? mPw.value.replace(/\s+/g, "") : mPw.value.trim() }); } else if (!v.email_password_set) return stMail("bad", "Enter the app password.");
      stMail("mut", "Saving..."); await api(`/devices/${did}/email`, "POST", { email, ...(sealedPassword ? { sealedPassword } : {}) }); stMail("ok", "Saved. The password is locked so only the phone can read it. The phone sets the account up at its next check-in."); mPw.value = ""; redraw();
    } catch (e) { stMail("bad", e.message); }
  };
  const emailSec = sec("Email", h("p", { class: E ? "ok" : "mut" }, E ? `Account: ${E.address}${v.email_password_set ? "" : " (no password yet)"}. ${mailState ? (mailState.configured ? "The phone has set it up." : mailState.error ? "The phone says: " + mailState.error : "Waiting for the phone.") : "Waiting for the phone's next check-in."}` : "No email account yet."),
    h("p", { class: "mut" }, "Use an address made for the child, with an app password (not the normal password). The wizard on your computer can also test the login first; here the check happens on the phone."), field("Email address", mAddr), mGuide, field("App password", mPw),
    h("details", {}, h("summary", {}, "Server settings"), field("User name", mUser), field("Incoming (IMAP) server", mIh), h("div", { class: "row" }, mIp, mIs), field("Outgoing (SMTP) server", mSh), h("div", { class: "row" }, mSp, mSs)),
    h("div", { class: "row" }, h("button", { class: "pri", on: { click: saveMail } }, E ? "Save changes" : "Save and send to the phone"), E ? h("button", { on: { click: async () => { if (confirm("Remove the email account from this phone?")) { await act("/email/clear", {}, stMail, "Removed.").then(redraw, () => {}); } } } }, "Remove the account") : null), stMail.el);
  const stCal = status(), cName = h("input", { placeholder: "Name on the phone, for example Family", "aria-label": "Calendar name" }), cLink = h("input", { placeholder: "https://calendar.google.com/calendar/ical/.../basic.ics", autocomplete: "off", "aria-label": "Calendar link" });
  const calSec = sec("Calendars", h("p", { class: "mut" }, "Family calendars shown on the phone, view only. Use a calendar's private iCal link (Google Calendar: Settings, the calendar, Integrate calendar, Secret address in iCal format). The link is locked so only the phone can read it."),
    ...(v.calendars.length ? v.calendars.map((c) => h("div", { class: "row" }, h("span", { class: c.url_set ? "ok" : "bad" }, `${c.url_set ? "✓" : "✗"} ${c.name}`), h("button", { on: { click: () => { if (confirm(`Remove ${c.name} from the phone?`)) act("/calendar/remove", { id: c.id }, stCal, "Removed.").then(redraw, () => {}); } } }, "Remove"))) : [h("p", { class: "mut" }, "No calendars yet.")]),
    field("Name", cName), field("Private link", cLink), h("div", { class: "row" }, h("button", { class: "pri", on: { click: async () => {
      try { const url = cLink.value.trim().replace(/^webcal:\/\//i, "https://"), name = cName.value.trim(); if (!/^https:\/\//i.test(url)) return stCal("bad", "The link must start with https:// or webcal://."); if (!name) return stCal("bad", "Give the calendar a name."); const id = [...crypto.getRandomValues(new Uint8Array(4))].map((b) => b.toString(16).padStart(2, "0")).join(""), { encKey } = await api(`/devices/${did}/enckey`); stCal("mut", "Saving...");
        await api(`/devices/${did}/calendar/add`, "POST", { id, name, sealedUrl: await seal({ recipientSpki: encKey, did, name: "calendar." + id, plaintext: url }) }); stCal("ok", "Added. The phone picks it up at its next check-in."); redraw(); } catch (e) { stCal("bad", e.message); } } } }, "Add calendar")), stCal.el);
  const weather = sec("Weather place", h("p", { class: "mut" }, "The weather on the home screen comes from Open-Meteo for the place below. The phone never asks for its own location for this."),
    ...weatherParts());

  // ---- Screen time and Battery -------------------------------------------------------------------------------------------------
  const days = Object.keys(v.usage).sort().reverse(); let day = days[0];
  const usageBox = h("div", {}), drawUsage = () => { const u = Object.entries(v.usage[day] ?? {}).sort((a, b) => b[1] - a[1]).slice(0, 12), mx = u[0]?.[1] || 1;
    usageBox.replaceChildren(...u.map(([pkg, sec_]) => h("div", { class: "bar" }, h("span", {}, lbl(pkg)), h("span", { class: "mut" }, sec_ >= 3600 ? `${Math.floor(sec_ / 3600)} h ${Math.round((sec_ % 3600) / 60)} min` : `${Math.max(1, Math.round(sec_ / 60))} min`), h("i", { style: `width:${Math.round((sec_ / mx) * 100)}%` })))); if (!u.length) usageBox.append(h("p", { class: "mut" }, "No usage reported yet.")); };
  drawUsage();
  const usage = sec("Screen time", days.length ? select(days.map((d) => [d, d]), day, (x) => { day = x; drawUsage(); }) : null, usageBox, h("p", { class: "mut" }, "Time an app was on screen, as reported by the phone. The home screen is not counted."));
  const P = v.power, bat = [];
  if (P.level != null) bat.push(h("div", {}, h("strong", {}, `${P.level}%`), P.plugged ? " charging" : "", P.hours_left ? ` · about ${P.hours_left} h left at the recent rate` : "", P.full_mah ? ` · battery about ${P.full_mah} mAh` : ""));
  if (P.on_battery?.mah_per_h != null) bat.push(h("div", { class: "mut" }, `Last 24 h on battery: ${P.on_battery.mah_per_h} mAh an hour over ${P.on_battery.hours} h.`));
  for (const [title, obj] of [["By screen", P.by_screen], ["By mode", P.by_mode], ["By location", P.by_location], ["By Wi-Fi", P.by_wifi]]) { const es = Object.entries(obj ?? {}).filter(([, x]) => x.mah_per_h != null); if (es.length) bat.push(h("div", { class: "mut" }, `${title}: `, es.map(([k, x]) => `${k} ${x.mah_per_h} mAh/h`).join(" · "))); }
  const R = v.reaped; if (R.closed || R.would) bat.push(h("div", { class: "mut" }, `Power saver, last 24 h: ${R.closed} closed${R.would ? `, ${R.would} would have been closed` : ""}. `, R.top.map(([n, c]) => `${n} ×${c}`).join(", ")));
  const D = v.radios ?? {}, span = (x) => (x >= 1 ? `${x} h` : `${Math.round(x * 60)} min`);
  const radioLine = (e) => `${new Date(e[0]).toLocaleString([], { weekday: "short", hour: "2-digit", minute: "2-digit", second: "2-digit" })}  ${e[1] ? "locked" : "unlocked"} · Wi-Fi ${e[2] ? "on" : "off"} · Bluetooth ${e[3] ? "on" : "off"}${e[4] < 0 ? "" : ` · mobile data ${e[4] ? "on" : "off"}`} · ${e[5]}`;
  bat.push(h("h3", {}, "Radios while locked"));
  if (!D.lines) bat.push(h("p", { class: "mut" }, "No radio log yet. The phone sends it from Phone Guard 0.5.2."));
  else {
    bat.push(D.locked_h ? h("div", {}, `Last ${D.window_hours} h: locked for ${span(D.locked_h)}, with every radio off for ${span(D.off_h)} of that.`) : h("div", { class: "mut" }, `Not locked in the last ${D.window_hours} h.`));
    if (D.on_why.length) bat.push(h("div", { class: "mut" }, "A radio was on while locked: ", D.on_why.map(([k, x]) => `${k} ${span(x)}`).join(" · ")));
    if (D.faults) bat.push(h("div", { class: "bad" }, `A radio was on when it should have been off, ${D.faults} time${D.faults > 1 ? "s" : ""}. Last: ${radioLine(D.last_fault)}`));
    bat.push(h("details", {}, h("summary", {}, "Radio log (newest first)"), ...D.latest.map((e) => h("div", { class: "mut" }, radioLine(e))), h("p", { class: "mut" }, "A line is added when something changes, with the radios as the phone read them back. It arrives with the next check-in, so the latest lines are usually from the check-in before.")));
  }
  const battery = sec("Battery and power saver", ...bat);

  // ---- Core software: the phone's system, Phone Guard and the apps of the image, in one table (hub/software.js) -----------------
  // Only this section is rebuilt when something changes (refreshCore), never the whole page, so nothing typed elsewhere is lost.
  const statusWords = (r) => r.state === "current" ? "Up to date" : r.state === "available" ? "Update available" : r.state === "queued" ? "Waiting for the phone"
    : r.state === "waiting" ? (r.detail ? `Waiting: ${r.detail}` : "Waiting for the phone") : r.state === "downloading" ? `Downloading${r.pct >= 0 ? " " + r.pct + "%" : ""}`
    : r.state === "installing" ? `Installing${r.pct >= 0 ? " " + r.pct + "%" : ""}` : r.state === "restart" ? "Installed. Restarts when the phone is idle" : `Failed: ${r.detail || "no reason was given"}`;
  let coreEl = null, coreBusy = false, checkErr = "";
  const coreSection = (v, fam) => {
    const stUp = status(), S = v.software ?? { rows: [], phone_seen: null, checked: null }, rows = S.rows ?? [], on = Boolean(fam.updates_enabled), SY = v.system_update;
    const plan = (r) => r.key === "system" ? { ask: `The phone downloads about ${Math.round((SY?.available?.size ?? 0) / 1e6)} MB over Wi-Fi, installs in the background and restarts by itself when it is not being used. If the new system does not start, it goes back to the old one.`, sub: "/system/update", body: {} }
      : r.key === "app" ? { ask: `Update Phone Guard to ${r.newest} on this phone?`, sub: "/update", body: {} }
        : { ask: `Update ${r.name} to ${r.newest} on this phone?`, sub: "/apps/update", body: { pkg: r.key } };
    const queueOne = (r) => { const p = plan(r); if (confirm(p.ask)) act(p.sub, p.body, null).then(refreshCore, (e) => (NOTHING.test(e.message) ? refreshCore() : stUp("bad", e.message))); };
    const cancel = (r) => act("/apps/command/cancel", { id: r.job }, null).then(refreshCore, (e) => stUp("bad", e.message));
    const ready = rows.filter((r) => r.state === "available" && !r.job && !r.detail);
    const updateAll = async () => {
      let ask = `Update ${ready.map((r) => `${r.name} to ${r.newest}`).join(", ")} on this phone?`;
      if (ready.some((r) => r.key === "system")) ask += " The system update downloads over Wi-Fi, installs in the background and restarts by itself when the phone is not being used.";
      if (!confirm(ask)) return;
      for (const r of ready) { const p = plan(r); try { await act(p.sub, p.body, null); } catch (e) { if (!NOTHING.test(e.message)) { stUp("bad", e.message); return; } } }
      refreshCore();
    };
    const rowEl = (r) => {
      const late = (r.state === "queued" || r.state === "waiting") && r.at && Date.now() - r.at > 30 * 60e3;
      let action = null;
      if (r.job && ["queued", "waiting", "current"].includes(r.state)) action = h("button", { on: { click: () => cancel(r) } }, "Cancel");
      else if (!r.job && r.state === "available" && !r.detail) action = h("button", { class: "pri", disabled: !on, on: { click: () => queueOne(r) } }, "Update");
      else if (!r.job && r.state === "failed") action = h("button", { class: "pri", disabled: !on, on: { click: () => queueOne(r) } }, "Try again");
      return h("tr", {}, h("td", { "data-label": "Software" }, r.name), h("td", { "data-label": "On the phone" }, r.installed), h("td", { "data-label": "Newest", class: r.newest && r.state !== "current" ? "" : "none" }, r.newest && r.state !== "current" ? r.newest : "-"),
        h("td", { "data-label": "Status", class: r.state === "failed" ? "bad" : "" }, statusWords(r),
          late ? h("small", {}, ` (the phone was last heard from ${ago(S.phone_seen)})`) : null,
          r.state === "available" && r.detail ? h("small", { class: "mut" }, r.detail) : null),
        h("td", { "data-label": "" }, action));
    };
    const others = (v.app_commands ?? []).filter((c) => !LOG_UPDATE.includes(c.kind) && !ASK_KINDS.includes(c.kind)), logs = (v.app_log ?? []).filter((e) => !LOG_UPDATE.includes(e[2])), hist = (v.app_log ?? []).filter((e) => LOG_UPDATE.includes(e[2]));
    const asks = (v.app_commands ?? []).filter((c) => ASK_KINDS.includes(c.kind));
    return sec("Core software",
      toSettings(on ? "Updates from here are on." : "Updates from here are off, so the Update buttons below are disabled."),
      h("p", { class: "mut" }, companionLine(fam.companion?.version, fam.latest?.companion?.version, fam.latest?.checked ? ago(fam.latest.checked) : "")),
      h("p", { class: "mut" }, `Phone last checked in ${ago(S.phone_seen)} · Newest versions checked ${ago(S.checked)} `, h("button", { on: { click: () => { checkErr = ""; api("/check-updates", "POST", {}).then(refreshCore, (e) => { checkErr = `Could not look for a newer release: ${e.message}`; refreshCore(); }); } } }, "Check now"), checkErr ? h("span", { class: "bad" }, " " + checkErr) : null),
      rows.length ? h("table", { class: "soft" }, h("thead", {}, h("tr", {}, ["Software", "On the phone", "Newest", "Status", ""].map((t) => h("th", {}, t)))), h("tbody", {}, rows.map(rowEl)))
        : h("p", { class: "mut" }, "This phone has not reported its software yet."),
      ready.length >= 2 ? h("button", { class: "pri", disabled: !on, on: { click: updateAll } }, `Update all (${ready.length})`) : null,
      h("p", { class: "mut" }, "Apps you install yourself are not managed here: update them on the phone in its app store."),
      others.length || logs.length || asks.length ? h("h3", {}, "Removals and installs") : null,
      asks.map((c) => h("div", { class: "row" }, `${c.name}: ${c.progress ? `${c.progress} (as of ${ago(v.device.last_seen)})` : "waiting for the phone (within a minute or so if it is in use, otherwise about 15 minutes)"}`, h("button", { on: { click: () => act("/apps/command/cancel", { id: c.id }, stUp).then(refreshCore, () => {}) } }, "Cancel"))),
      others.map((c) => h("div", { class: "row" }, `${c.kind === "remove" ? "Remove" : "Install"} ${c.name}: ${c.progress ? `${c.progress} (as of ${ago(v.device.last_seen)})` : "waiting for the phone (within a minute or so if it is in use, otherwise about 15 minutes)"}`, h("button", { on: { click: () => act("/apps/command/cancel", { id: c.id }, stUp).then(refreshCore, () => {}) } }, "Cancel"))),
      logs.map((e) => h("div", { class: e[3] === "done" ? "ok" : "bad" }, `${new Date(e[0]).toLocaleString()}: ${ASK_KINDS.includes(e[2]) ? e[1] : `${e[2]} ${e[1]}`}: ${e[3]}${e[4] ? " (" + e[4] + ")" : ""}`)),
      h("details", { class: "hist" }, h("summary", {}, "History"), hist.length ? hist.map((e) => h("div", { class: e[3] === "done" ? "ok" : "bad" }, `${new Date(e[0]).toLocaleString()}: ${e[1]}: ${e[3] === "done" ? "installed" : "failed"}${e[4] ? " (" + e[4] + ")" : ""}`)) : h("p", { class: "mut" }, "No updates yet.")),
      stUp.el);
  };
  // the section is rebuilt in place from the phone's and the family's answers; it asks again every 20 seconds while something is under way
  const again = () => { clearTimeout(coreTimer); coreTimer = setTimeout(refreshCore, 20000); };
  const refreshCore = async () => {
    clearTimeout(coreTimer); coreTimer = 0;
    if (!coreEl?.isConnected) return;   // the section is not on screen any more (another page, or the page was redrawn): stop
    // hold off only while something is being typed or picked there: a button that was just tapped keeps the focus, and must not stop the refresh
    if (coreEl.contains(document.activeElement) && document.activeElement.matches("input:not([type=checkbox]), textarea, select")) return again();
    try {
      const [nv, nf] = await Promise.all([api(`/devices/${did}/view`), api("/options")]);
      if (!coreEl.isConnected) return;
      const open = [...coreEl.querySelectorAll("details")].map((d) => d.open);   // History stays as the parent left it
      const el = coreSection(nv, nf); el.querySelectorAll("details").forEach((d, i) => { d.open = open[i] ?? d.open; }); coreEl.replaceWith(el); coreEl = el; coreBusy = (nv.software?.rows ?? []).some((r) => SOFT_BUSY.has(r.state));
    } catch { /* keep the old picture; the next look tries again */ }
    if (coreBusy) again();
  };
  coreEl = coreSection(v, fam); coreBusy = (v.software?.rows ?? []).some((r) => SOFT_BUSY.has(r.state));
  clearTimeout(coreTimer); coreTimer = 0; if (coreBusy) again();
  // the newest release is looked up without being asked: when this page is opened and the last look is over 10 minutes old
  if (!fam.latest?.checked || Date.now() - fam.latest.checked > 10 * 60_000) api("/check-updates", "POST", {}).then(refreshCore, (e) => { checkErr = `Could not look for a newer release: ${e.message}`; refreshCore(); });

  // ---- Apps: new apps, the matrix (one row per app), the app page, Add apps and Overnight updates -------------------------------
  const stApps = status(), upd = v.device.state?.updates, updApps = upd?.apps ?? [], store = v.store, au = overnightSettings(v.auto_update);
  const allowedFn = (m, pkg) => (v.modes[m].allow ?? []).includes(pkg);
  const modeObjs = modeIds.map((m) => ({ id: m, name: mname(m) }));
  const rowsAll = appRows({ apps: v.apps, modes: modeObjs, allowed: allowedFn, storePkgs: storePackages(updApps, store.installed) });
  const newApps = h("div", {}, pendingOf(v).map((a) => { const picks = Object.fromEntries(modeIds.map((m) => [m, false])), stN = status();
    return h("div", { class: "card warn" }, h("strong", {}, `New app: ${a.label}`), h("div", { class: "row" }, "Allow in:", modeIds.map((m) => h("label", {}, check(false, (c) => (picks[m] = c)), " " + mname(m)))),
      h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => act("/apps/approve", { pkg: a.pkg, modes: modeIds.filter((m) => picks[m]) }, stN).then(redraw, () => {}) } }, "Allow"), h("button", { on: { click: () => act("/apps/dismiss", { pkg: a.pkg }, stN).then(redraw, () => {}) } }, "Keep hidden")), stN.el); }));
  const appRow = (r) => h("div", { class: "arow approw", role: "button", tabindex: "0", on: { click: () => to(`apps/${r.pkg}`), keydown: (e) => { if (e.key === "Enter") to(`apps/${r.pkg}`); } } },
    face({ initials: r.letter, colour: colourOf(r.pkg) }, 34),
    h("div", { class: "pbody" }, h("strong", {}, r.label), r.store ? h("small", { class: "mut" }, "from the app store") : null),
    h("div", { class: "pills", "aria-label": `Allowed in: ${r.modes.filter((m) => m.on).map((m) => m.name).join(", ") || "no mode"}` }, r.modes.map((m) => h("span", { class: `pill ${m.on ? "on" : "off"}`, "aria-hidden": "true", title: `${m.name}: ${m.on ? "allowed" : "not allowed"}` }, String(m.name).split("/")[0]))),   // filled = allowed
    h("span", { class: "chev", "aria-hidden": "true" }, "›"));
  const filterMode = modeIds.includes(appFilter) ? appFilter : "all";
  const chips = h("div", { class: "chips", role: "group", "aria-label": "Show apps" }, [["all", "All"], ...modeIds.map((m) => [m, mname(m)])].map(([id, text]) => h("button", { class: `chip${filterMode === id ? " on" : ""}`, "aria-pressed": String(filterMode === id), on: { click: () => { appFilter = id; redraw(); } } }, text)));
  const bulk = filterMode !== "all" && rowsAll.length ? h("div", { class: "row" }, h("button", { on: { click: () => act("/apps/mode-all", { mode: filterMode, allowed: true }, stApps, "Saved.").then(redraw, () => {}) } }, `Allow all in ${mname(filterMode)}`), h("button", { on: { click: () => act("/apps/mode-all", { mode: filterMode, allowed: false }, stApps, "Saved.").then(redraw, () => {}) } }, `Block all in ${mname(filterMode)}`)) : null;
  const listOf = h("div", {}, rowsAll.length ? appGroups(rowsAll, filterMode, modeObjs).map((g) => h("div", {}, g.title ? h("h3", {}, g.title) : null, h("div", { class: "card approws" }, g.rows.map(appRow))))
    : h("p", { class: "mut" }, "The phone has not reported its apps yet. They appear after its next check-in."));
  const addRow = h("div", { class: "card alist" }, areaRow("Add apps", "App store, WhatsApp, Spotify", "apps/add"), areaRow("Overnight updates", overnightLine(), "apps/overnight"));
  const appsPage = [pageHead("Apps", ""), pendingOf(v).length ? h("h2", {}, "New apps waiting") : null, newApps, h("h2", {}, "Apps on the phone"), chips, bulk, stApps.el, listOf, h("h2", {}, "More"), addRow];

  // one app: a switch per mode, the menu and notification switches, overnight, and remove
  const appPage = (pkg) => {
    const a = v.apps.find((x) => x.pkg === pkg), stAp = status();
    if (!a) return [pageHead("Apps", "apps"), h("p", { class: "mut" }, "That app is not on the phone any more.")];
    const label = a.label || pkg;
    const modeSw = (m) => { const cb = check(allowedFn(m, pkg), (c) => act("/apps/mode", { pkg, mode: m, allowed: c }, stAp, "Saved.").catch(() => { cb.checked = !c; }), { "aria-label": `${label} in ${mname(m)}` });
      return h("label", { class: "fld chk" }, cb, h("span", {}, mname(m))); };
    // a list setting: the whole list is read again before it is written, so nothing saved elsewhere is undone
    const listSw = (text, hint, key, initial) => { const cb = check(initial, async (c) => {
      try { const fresh = await api(`/devices/${did}/view`); await act("/child", { patch: { [key]: toggleList(fresh[key] ?? [], pkg, c) } }, stAp, "Saved."); } catch (e) { cb.checked = !c; stAp("bad", e.message); } }, { "aria-label": text });
      return h("label", { class: "fld chk" }, cb, h("span", {}, text, hint ? h("small", {}, hint) : null)); };
    const overnight = overnightHandles(updApps, pkg) ? (() => { const cb = check(!overnightSettings(v.auto_update).exclude.includes(pkg), async (c) => {
      try { const fresh = await api(`/devices/${did}/view`); await act("/child", { patch: { auto_update: overnightWith(fresh.auto_update, pkg, c) } }, stAp, "Saved."); } catch (e) { cb.checked = !c; stAp("bad", e.message); } }, { "aria-label": "Update it overnight" });
      return h("label", { class: "fld chk" }, cb, h("span", {}, "Update it overnight", h("small", {}, "On Wi-Fi, in the overnight window. Untick to leave it as it is."))); })() : null;
    return [pageHead("Apps", "apps"), h("h2", {}, label), stAp.el,
      sec(`When ${v.name} can use it`, ...modeIds.map(modeSw)),
      sec("On the phone",
        listSw("Show in the main menu", "Otherwise under Android Apps.", "pinned", (v.pinned ?? []).includes(pkg)),
        listSw("Clear its notifications", "As they arrive.", "notes_hide", (v.notes_hide ?? []).includes(pkg)),
        listSw("Never close it to save battery", "Apps that must stay ready to ring, deliver or sync.", "keep_running", (v.keep_running ?? []).includes(pkg)),
        overnight),
      pkg === OWN_PACKAGE ? null : sec("Remove", h("p", { class: "mut" }, "Asks the phone to uninstall this app."),
        h("div", { class: "row" }, h("button", { on: { click: () => { if (confirm(`Remove ${label} from the phone?`)) act("/apps/command", { kind: "remove", pkg, name: label }, stAp, "Removal queued for the phone.").then(redraw, () => {}); } } }, "Remove from the phone"))),
      h("p", { class: "mut small" }, pkg)];
  };
  // Add apps: the app store (Aurora), WhatsApp and Spotify, each with its existing button and status
  const stStore = status(), stApp = status(), off = waState?.setup?.official, appLine = sp.installed ? ["ok", "The Spotify app is on the phone."] : sp.waiting ? ["mut", "Waiting for the phone to fetch the Spotify app through the app store (it needs Wi-Fi and a check-in)."]
    : !sp.store ? ["mut", "The Spotify app is not on the phone yet, and the app store has to be put on the phone first (see Aurora Store above)."]
    : !sp.can ? ["mut", "The Spotify app is not on the phone yet. This phone's app is too old to fetch it by itself: update Phone Guard first."]
    : ["mut", sp.connected ? "The Spotify app is not on the phone yet." : "The Spotify app will be put on the phone once Spotify is connected."];
  const spFail = !sp.installed && !sp.waiting && sp.last && !sp.last.ok ? h("p", { class: "bad" }, "The last try stopped: " + sp.last.detail) : null;
  const addPage = [pageHead("Add apps", "apps"),
    sec("App store (Aurora Store)", h("p", { class: "mut" }, "Aurora lets apps be installed from Google Play, with no Google account. It runs as its own app, not in the Phone Guard look. It stays hidden until you allow it under Apps for the modes where you want it (for example free time); any app it installs also starts hidden until you allow it."),
      h("p", {}, store.installed ? `Aurora Store is on this phone (version ${store.version} was sent).` : store.waiting ? "Waiting for the phone to install it (it needs Wi-Fi and will do it at a check-in)." : "Aurora Store is not on this phone."),
      store.installed || store.waiting ? null : h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => act("/apps/command", { kind: "install", pkg: "com.aurora.store" }, stStore, "Sent. The phone installs it at its next check-in.").then(redraw, () => {}) } }, "Install Aurora Store on this phone")),
      toSettings(`Installed automatically on new phones: ${store.auto ? "on" : "off"}.`), stStore.el,
      h("p", { class: "mut" }, "First time only: once Aurora is allowed, open it on the phone (in a mode with touch) and follow its welcome screens: pick the session installer, allow notifications, then choose Anonymous to sign in.")),
    sec("WhatsApp", off?.installed ? h("p", { class: "ok" }, "Official WhatsApp is on the phone" + (off.version ? " (version " + off.version + ")" : "") + ".") : h("div", { class: "row" }, h("button", { on: { click: () => act("/apps/command", { kind: "storeinstall", pkg: "com.whatsapp" }, stI, "Asked the phone to fetch WhatsApp.").then(redraw, () => {}) } }, "Install WhatsApp on the phone"), stI.el),
      h("p", { class: "mut" }, "Linking and who it talks to are under Services, WhatsApp.")),
    sec("Spotify", h("p", { class: appLine[0] }, appLine[1]), spFail,
      !sp.installed && !sp.waiting && sp.store && sp.can ? h("div", { class: "row" }, h("button", { on: { click: () => act("/apps/command", { kind: "storeinstall", pkg: "com.spotify.music" }, stApp, "Asked the phone to fetch Spotify.").then(redraw, () => {}) } }, "Put the Spotify app on the phone")) : null, stApp.el,
      h("p", { class: "mut" }, "Connecting Spotify is under Services, Music.")),
  ];

  // Overnight updates: the apps the store installed are updated at a quiet time; the per-app switches are on each app's page
  const DAY = 86400000, stU = status(), uRes = upd?.results ?? [], uFail = uRes.filter((r) => r.status === "failed"), uDone = uRes.filter((r) => r.status === "updated");
  const uOn = check(au.on, () => {}), uData = check(au.data, () => {}), uAt = h("input", { type: "time", value: au.at, "aria-label": "Update time" }), uLen = h("input", { type: "number", min: 10, max: 480, value: au.len, "aria-label": "Window length in minutes" });
  const noWifiWeek = upd && upd.why === "no Wi-Fi" && Date.now() - (upd.lastWifi || upd.at || Date.now()) > 7 * DAY;
  const overnightPage = [pageHead("Overnight updates", "apps"),
    sec("Overnight updates", h("p", { class: "mut" }, "At a quiet time the phone wakes up and updates the apps the app store installed (Spotify, WhatsApp and so on) when nobody is using them. The app store itself and Phone Guard are never updated this way; Phone Guard has its own update. Each app's own page can leave it out. If an update changes how an app looks, steps the phone does by itself (for example downloading a Spotify playlist) may stop working: a failure shows up here and nothing else is affected."),
      h("label", { class: "fld chk" }, uOn, h("span", {}, "Update apps overnight", h("small", {}, "Untick to pause updates for this phone."))),
      h("label", { class: "fld chk" }, uData, h("span", {}, "Allow mobile data", h("small", {}, "Off: Wi-Fi only. Updates can be large."))),
      field("Window starts", uAt, "The phone's local time. Default 03:00."), field("Window length (minutes)", uLen, "No new update starts after this. Playlist downloads and updates take turns."),
      h("button", { class: "pri", on: { click: async () => {
        try { const fresh = await api(`/devices/${did}/view`); await act("/child", { patch: { auto_update: { on: uOn.checked, data: uData.checked, at: uAt.value || "03:00", len: Number(uLen.value) || 60, exclude: overnightSettings(fresh.auto_update).exclude } } }, stU, "Saved."); } catch (e) { stU("bad", e.message); }
      } } }, "Save"), stU.el,
      !upd?.at ? h("p", { class: "mut" }, "No overnight check has run yet.") : h("p", { class: "mut" }, "Last check " + ago(upd.at) + (upd.why ? ": " + upd.why : ".") + (uDone.length ? " Updated " + uDone.length + "." : "")),
      noWifiWeek ? h("p", { class: "bad" }, "No Wi-Fi for a week, so nothing has updated. Allow mobile data above, or check the Wi-Fi.") : null,
      uFail.length ? h("p", { class: "bad" }, "Could not update: " + uFail.map((r) => `${r.name} (${r.detail})`).join("; ")) : null,
      uRes.length ? h("ul", { class: "mut" }, uRes.map((r) => h("li", {}, `${r.name}: ` + (r.status === "updated" ? `${r.from} to ${r.to}` : r.status === "current" ? `up to date (${r.to})` : r.status === "skipped" ? `skipped, ${r.detail}` : `failed, ${r.detail} (${r.from})`)))) : null,
      h("p", { class: "mut" }, `Apps it updates: ${updApps.length ? updApps.map((a) => a.name).join(", ") : "none reported yet"}.`))];
  function overnightLine() { return !v.auto_update && !upd?.at ? "On, 03:00, Wi-Fi only" : `${au.on ? "On" : "Off"}, ${au.at}, ${au.data ? "mobile data allowed" : "Wi-Fi only"}${upd?.at ? ` · last check ${ago(upd.at)}` : ""}`; }

  // ---- Phone: picture and colour, look, screen lock, phone settings, manage ----------------------------------------------------
  const lookVals = { ...(v.look ?? {}) }, stLook = status();
  const lookFields = [["theme", "Theme"], ["font", "Font"], ["menu_style", "Menu style"], ["windows", "Windows"], ["colour", "Colour"], ["wall", "Wall"], ["shadow", "Shadow"], ["bars", "Bars"], ["font_display", "Display font"], ["font_text", "Text font"], ["font_label", "Label font"]].filter(([k]) => LOOK[k] || (k.startsWith("font_") && LOOK.font));
  const stLock = status(), lockPin = h("input", { type: "password", inputmode: "numeric", autocomplete: "off", maxlength: 8, placeholder: "4 to 8 digits", "aria-label": "New PIN" });
  const lk = v.lock?.phone, sent = v.lock?.sent, waiting = sent && lk?.rev !== sent.rev;
  const lockNow = !lk ? "The phone has not reported its lock yet." : lk.error ? `Problem: ${lk.error}` : lk.set ? (lk.by === "child" ? "A PIN is set (chosen on the phone)." : "A PIN is set (by you).") : "No PIN is set.";
  const setLockOp = async (op) => {
    try {
      let sealed; if (op === "set") { if (!/^\d{4,8}$/.test(lockPin.value)) return stLock("bad", "The PIN must be 4 to 8 digits."); const { encKey } = await api(`/devices/${did}/enckey`); sealed = await seal({ recipientSpki: encKey, did, name: "lock.pin", plaintext: lockPin.value }); }
      stLock("mut", "Saving..."); await api(`/devices/${did}/lock`, "POST", { op, ...(sealed ? { sealed } : {}) }); lockPin.value = ""; stLock("ok", op === "set" ? "Sent. The PIN is locked so only the phone can read it. It applies at the phone's next check-in." : "Sent. The PIN is removed at the phone's next check-in."); redraw();
    } catch (e) { stLock("bad", e.message); }
  };
  const lockSec = sec("Screen lock (PIN)", h("p", { class: "mut" }, "Your child can set their own PIN on the phone (Phone Guard settings). A PIN you set here replaces theirs, and clearing it removes any PIN, so you can always get back in."),
    h("p", {}, lockNow, waiting ? " A change is waiting for the phone to check in." : ""),
    lk && lk.supported === false ? h("p", { class: "mut" }, "This phone cannot be controlled from here (it is an Open phone). Its PIN is set on the phone only, and a forgotten PIN means erasing it.") : [
      field("New PIN", lockPin, "Numbers only. The phone asks for this to unlock."),
      h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => setLockOp("set") } }, "Set this PIN"), h("button", { on: { click: () => { if (confirm("Remove the PIN from this phone?")) setLockOp("clear"); } } }, "Remove the PIN"))], stLock.el);
  // ---- Phone: name and picture, appearance, screen lock, phone settings, manage, advanced: short rows, each a page ----------------
  const lookSelect = (k, label) => field(label, select([["", "Phone's own"], ...(LOOK[k] ?? LOOK.font)], lookVals[k] ?? "", (x) => (lookVals[k] = x)));
  const look = [h("p", { class: "mut" }, "A choice here wins over the phone's own for that setting. Leave 'Phone's own' to let the phone decide."),
    ...lookFields.filter(([k]) => k === "theme").map(([k, label]) => lookSelect(k, label)),
    field("Accent colour", h("input", { type: "color", value: lookVals.accent || "#d42a1e", on: { change: (e) => (lookVals.accent = e.target.value) } })),
    h("details", { class: "hist" }, h("summary", {}, "Advanced"), ...lookFields.filter(([k]) => k !== "theme").map(([k, label]) => lookSelect(k, label))),
    h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => patchChild({ look: lookVals }, stLook, "Saved.") } }, "Save look"), h("button", { on: { click: () => patchChild({ look: null }, stLook, "The phone chooses its own look.") } }, "Let the phone choose")), stLook.el];
  const stPh = status();
  const phoneSet = [h("label", { class: "fld" }, h("span", {}, "Alarm volume on the phone"), select([["", "Phone chooses"], ...[1, 2, 3, 4, 5, 6, 7].map((n) => [n, String(n)])], v.alarm_volume ?? "", (x) => patchChild({ alarm_volume: x === "" ? null : Number(x) }, stPh, "Saved."))),
    h("label", { class: "fld chk" }, check(v.time_local, (c) => patchChild({ time_local: c }, stPh, "Saved.")), h("span", {}, "Time can be set on the phone", h("small", {}, "Adds a Set time screen to the phone's Clock app. Off keeps the time from the network."))), stPh.el];
  const stAdv = status();
  const advanced = [h("p", { class: "mut" }, "For checking the power saver. Nothing here is needed for normal use; the Battery page shows what it did."),
    h("label", { class: "fld chk" }, check(v.idle_dry_run, (c) => patchChild({ idle_dry_run: c }, stAdv, "Saved.")), h("span", {}, "Power saver: only report, do not act", h("small", {}, "Shows what it would have closed without closing anything. While this is ticked the radios do not go off either."))), stAdv.el];
  const stBadge = status(), setBadge = (change, ok) => act("/badge", change, stBadge, ok).then(redraw, () => {});
  const picker = h("input", { type: "file", accept: "image/*", "aria-label": "Choose a picture", on: { change: async (e) => {
    const file = e.target.files?.[0]; if (!file) return;
    try { await setBadge({ pic: await squarePicture(file) }, "Picture saved."); } catch { stBadge("bad", "That picture could not be read. Try a JPEG or PNG photo."); }
  } } });
  const pictureSec = sec("Picture and colour", h("p", { class: "mut" }, "Shown on the family page and the map, so it is clear who is who. The picture is cut to a small square in your browser and kept in your own companion: it is not sent to the phone or to the map service. A second phone for the same person can have the same picture."),
    h("div", { class: "row" }, face({ ...v.badge, initials: initials(v.name) }, 64), picker, v.badge?.pic ? h("button", { on: { click: () => setBadge({ pic: null }, "Initials will be shown.") } }, "Use initials") : null),
    h("div", { class: "row", role: "group", "aria-label": "Colour" }, COLOURS.map((c, i) => h("button", { class: `swatch${v.badge?.colour === c ? " on" : ""}`, style: `--c:${c}`, "aria-label": `Colour ${i + 1}`, "aria-pressed": String(v.badge?.colour === c), on: { click: () => setBadge({ colour: c }, "Colour saved.") } }))),
    stBadge.el);
  const stName = status(), nm = h("input", { value: v.name, "aria-label": "Phone name" });
  const nameSec = [field("Name", h("div", { class: "row" }, nm, h("button", { on: { click: () => act("/rename", { name: nm.value }, stName, "Renamed.").then(redraw, () => {}) } }, "Rename"))), stName.el];
  const stM = status(), others = all.filter((x) => x.did !== did), copyFrom = { id: others[0]?.did, parts: { timetable: true, holiday: false, restrictions: false, mode_options: false, whatsapp: false } };
  const manageSec = [others.length ? h("div", { class: "fld" }, h("span", {}, "Copy settings from another phone", h("small", {}, "App lists are never copied: they depend on what is installed.")), select(others.map((x) => [x.did, x.name ?? x.model]), copyFrom.id, (x) => (copyFrom.id = x)),
    h("div", { class: "row" }, Object.keys(copyFrom.parts).map((p) => h("label", {}, check(copyFrom.parts[p], (c) => (copyFrom.parts[p] = c)), " " + ({ timetable: "Timetable", holiday: "Holiday", restrictions: "Restrictions", mode_options: "Mode settings", whatsapp: "WhatsApp" })[p]))),
    h("button", { on: { click: () => act("/copy", { from: copyFrom.id, parts: Object.keys(copyFrom.parts).filter((p) => copyFrom.parts[p]) }, stM, "Copied.").then(redraw, () => {}) } }, "Copy")) : h("p", { class: "mut" }, "There is no other phone to copy settings from."),
    h("div", { class: "row" }, h("button", { on: { click: () => { if (confirm("Release this phone? It will switch off all of Phone Guard's controls and stop being managed.")) act("/release", {}, stM, "The phone will be released at its next check-in.").catch(() => {}); } } }, "Release the phone"),
      h("button", { on: { click: async () => { if (confirm("Forget this phone? It is removed from this page and can no longer check in. Release it first if you want it unlocked.")) { await act("/forget", {}, stM).catch(() => {}); go("devices"); } } } }, "Forget the phone")), stM.el];
  const lookName = (LOOK.theme ?? []).find(([k]) => k === v.look?.theme)?.[1] ?? "phone's own";
  const phoneRows = () => [pageHead(AREAS.phone, ""), h("div", { class: "card alist" },
    areaRow("Name and picture", `${v.name}, ${v.badge?.pic ? "with a picture" : "shown by initials"}`, "phone/name"),
    areaRow("Appearance", `Theme: ${lookName} · accent: ${v.look?.accent ? "chosen" : "phone's own"}`, "phone/look"),
    areaRow("Screen lock", lk?.set ? "PIN set" : lk ? "No PIN" : "Not reported yet", "phone/lock"),
    areaRow("Backup", !v.backup ? "Off" : v.backup_phone?.last ? `Last backup ${ago(v.backup_phone.last)}` : "On, nothing backed up yet", "phone/backup"),
    areaRow("Phone settings", `Alarm volume ${v.alarm_volume ?? "chosen by the phone"} · time ${v.time_local ? "can be set on the phone" : "from the network"}`, "phone/settings"),
    areaRow("Manage", "Copy settings from another phone, release or forget", "phone/manage"),
    areaRow("Advanced", v.idle_dry_run ? "Power saver only reports" : "Power saver acts as normal", "phone/advanced"))];
  // ---- Backup: contacts, texts, calls and the phone's choices, encrypted on the phone. This page restores them; it cannot show them.
  const backupPage = () => {
    const box = h("div", {}, h("p", { class: "mut" }, "Loading...")), stB = status();
    const fill = async () => {
      const { key, list } = await api("/backup");
      const newCode = (replace) => {
        const holder = h("div", {});
        const make = async () => {
          const { code, record } = await makeBackupKey();
          holder.replaceChildren(h("div", { class: "card" },
            h("p", {}, h("strong", {}, "Your recovery code")), h("p", {}, h("code", { style: "font-size:1.3em;user-select:all" }, code)),
            h("p", {}, "Write it down and keep it safe. It is shown only now, and without it the backups cannot be restored."),
            h("div", { class: "row" }, h("button", { class: "pri", on: { click: async () => { await api("/backup/key", "POST", { ...record, replace }); await act("/child", { patch: { backup: true } }, stB, "Backup is on."); redraw(); } } }, "I have written it down"))));
        };
        holder.append(h("div", { class: "row" }, h("button", { class: replace ? "" : "pri", on: { click: () => { if (!replace || confirm("Make a new recovery code? All existing backups are deleted.")) make().catch((e) => stB("bad", e.message)); } } }, replace ? "Lost the code? Make a new one" : "Set up backup")));
        return holder;
      };
      if (!key) return box.replaceChildren(h("p", {}, "Once a day, on Wi-Fi, the phone saves its contacts, texts, call log and choices to your companion. They are encrypted on the phone first. You can restore them, but not read them."), newCode(false));
      const phone = v.backup_phone ?? {}, code = h("input", { type: "text", autocomplete: "off", autocapitalize: "characters", placeholder: "XXXX-XXXX-XXXX-XXXX-XXXX" });
      const restore = async (b) => {
        if (!confirm(`Restore the backup from ${new Date(b.t).toLocaleString("en-GB")} to ${v.name}? What is on the phone stays; missing things are added back.`)) return;
        try {
          stB("mut", "Checking the code...");
          const priv = await openBackupKey(key, code.value), { encKey } = await api(`/devices/${did}/enckey`);
          await act("/restore", { id: b.id, sealed: await seal({ recipientSpki: encKey, did, name: "backup.key", plaintext: priv }) }, stB, "Asked. The phone restores at its next check-in.");
          redraw();
        } catch (e) { stB("bad", e.message); }
      };
      box.replaceChildren(
        h("label", { class: "fld chk" }, check(v.backup, (c) => patchChild({ backup: c }, stB, "Saved.")), h("span", {}, "Back up this phone every day", h("small", {}, "On Wi-Fi only."))),
        v.backup ? h("div", { class: "row" }, h("button", { on: { click: () => act("/backup/now", {}, stB, "Asked. The phone backs up at its next check-in.").catch(() => {}) } }, "Back up now")) : null,
        phone.error ? h("p", { class: "bad" }, `The phone's last try failed: ${phone.error}`) : null,
        v.restoring ? h("p", { class: "ok" }, "Restore asked: waiting for the phone. ", h("button", { on: { click: () => act("/restore", { id: null }, stB, "Cancelled.").then(redraw, () => {}) } }, "Cancel")) : null,
        !v.restoring && v.restored ? h("p", { class: v.restored.ok ? "ok" : "bad" }, v.restored.ok ? `Restored ${ago(v.restored.at)}: added ${holds(v.restored)}.` : `The restore did not work: ${v.restored.error ?? "unknown reason"}`) : null,
        h("h2", {}, "Backups"),
        list.length ? h("div", {}, h("label", { class: "fld" }, h("span", {}, "Recovery code", h("small", {}, "Needed to restore.")), code),
          h("div", { class: "card" }, list.map((b) => h("div", { class: "fld" }, h("span", {}, `${new Date(b.t).toLocaleString("en-GB")} · ${b.name}`, h("small", {}, holds(b.info))),
            h("div", { class: "row" }, h("button", { on: { click: () => restore(b) } }, "Restore to this phone"), h("button", { on: { click: () => { if (confirm("Delete this backup?")) api("/backup/delete", "POST", { id: b.id }).then(fill, (e) => stB("bad", e.message)); } } }, "Delete"))))))
          : h("p", { class: "mut" }, "No backups yet."),
        newCode(true));
    };
    fill().catch((e) => box.replaceChildren(h("p", { class: "bad" }, e.message)));
    return [pageHead("Backup", "phone"), box, stB.el];
  };
  const phoneContent = () => {
    if (sub === "backup") return backupPage();
    const parts = { name: [pageHead("Name and picture", "phone"), nameSec, pictureSec], look: [pageHead("Appearance", "phone"), ...look], lock: [pageHead("Screen lock", "phone"), lockSec],
      settings: [pageHead("Phone settings", "phone"), ...phoneSet], manage: [pageHead("Manage this phone", "phone"), ...manageSec], advanced: [pageHead("Advanced", "phone"), ...advanced] };
    return Object.hasOwn(parts, sub) ? parts[sub] : phoneRows();
  };

  // ---- Services: one card per service; its forms are on its own page (services/<name>) --------------------------------------------
  const stations = (v.radio_stations ?? []).length, placed = v.location, calendars = v.calendars?.length ?? 0;
  const stWake = status(), wk = v.wake ?? {}, wNum = h("input", { value: wk.number ? "+" + wk.number : "", placeholder: "The phone's own number, e.g. 07700 900701", autocomplete: "off", "aria-label": "The phone's own number" });
  const wakeLast = wk.last ? `Last text ${ago(wk.last.at)}: ${wk.last.ok ? "sent" : "not sent (" + wk.last.detail + ")"}.` : "";
  const wakeSec = sec("Wake by text", h("p", { class: "mut" }, "When you ask for Track now, a ring or a message and this phone will not check in for more than two minutes, the companion can text it. The text turns data on and makes the phone check in at once. The child never sees it. With a text service set up in Settings, and this switched on, the companion sends it by itself. Without one, it asks you, and your own phone sends it: you only press send."),
    h("p", { class: v.device.state?.wake === true ? "ok" : "mut" }, v.device.state?.wake === true ? "The phone can be woken by text." : "The phone needs the newest Phone Guard before it can be woken by text."),
    !v.wake_account ? h("p", { class: "bad" }, "The text service is not set up yet: add it in Settings.") : null,
    field("The phone's number", wNum, wk.from === "phone" ? "Found from the phone's SIM. Type another to replace it." : wk.from === "parent" ? "As you typed it." : "The phone has not reported its number (many SIMs do not): type the SIM number in the phone. Needed before this can be switched on."),
    h("div", { class: "row" }, h("button", { on: { click: () => act("/wake", { number: wNum.value }, stWake, wNum.value.trim() ? "Number saved." : "Number removed.").then(redraw, () => {}) } }, "Save the number")),
    h("label", { class: "fld chk" }, check(!!wk.on, (c) => { if (c && !wNum.value.trim()) { stWake("bad", "Add the phone's number first, then switch this on."); return redraw(); } act("/wake", { on: c, number: wNum.value }, stWake, c ? "On." : "Off.").then(redraw, () => {}); }), h("span", {}, "Send it automatically from the companion", h("small", {}, "Needs the text service in Settings."))),
    wakeLast ? h("p", { class: wk.last.ok ? "ok" : "mut" }, wakeLast) : null,
    h("div", { class: "row" },
      h("button", { on: { click: () => textAwake({ api, did, name: v.name }).catch((e) => stAsk("bad", e.message)) } }, "Wake by text from my phone"),
      h("button", { on: { click: async () => { try { const r = await act("/wake/send", {}, stWake, "Sent."); if (!r.ok) stWake("bad", r.why || "Not sent."); redraw(); } catch { /* shown */ } } } }, "Send a test text")), stWake.el);
  const stUn = status(), un = v.unlock ?? {}, modeList = Object.entries(v.modes ?? {}).map(([id, m]) => [id, m.name ?? id]);
  const unModes = new Set(un.modes ?? []), unChecks = modeList.map(([id, name]) => [id, check(unModes.has(id), () => {}), name]);
  const codeMode = select(modeList.filter(([id]) => unModes.has(id)), (un.modes ?? [])[0] ?? "", () => {}), codeLen = select([[30, "30 minutes"], [60, "1 hour"], [120, "2 hours"], [240, "4 hours"]], 60, () => {}), codeOut = h("div", {});
  const unlockSec = sec("Unlock code", h("p", { class: "mut" }, "A code you make here and the child types on the phone (*#, then the six digits, then the green key) to move it to a mode for a while. It works with no data. A code works once, for about ten minutes, only for the mode and length you chose."),
    h("p", { class: un.phone_can ? "ok" : "mut" }, un.phone_can ? "The phone accepts codes." : "The phone needs the newest Phone Guard before it accepts codes."),
    h("div", { class: "fld" }, h("span", {}, "Modes a code may unlock", h("small", {}, "Choose only modes you are happy for the child to reach.")), ...unChecks.map(([, c, name]) => h("label", { class: "chk" }, c, h("span", {}, name)))),
    h("label", { class: "fld chk" }, check(!!un.on, (c) => act("/unlock", { on: c, modes: unChecks.filter(([, b]) => b.checked).map(([id]) => id) }, stUn, c ? "On." : "Off.").then(redraw, () => {})), h("span", {}, "Allow unlock codes for this phone")),
    h("div", { class: "row" }, h("button", { on: { click: () => act("/unlock", { modes: unChecks.filter(([, b]) => b.checked).map(([id]) => id) }, stUn, "Saved.").then(redraw, () => {}) } }, "Save the modes")),
    un.on ? [field("Mode", codeMode), field("For", codeLen),
      h("div", { class: "row" }, h("button", { class: "pri", on: { click: async () => { try { const r = await act("/unlock/code", { mode: codeMode.value, minutes: Number(codeLen.value) }, stUn, "Made."); codeOut.replaceChildren(h("p", {}, h("strong", { style: "font-size:2rem;letter-spacing:.2em" }, "*#" + r.code), h("small", { class: "mut" }, " until " + new Date(r.until).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" }) + " (ten minutes at most; once)"))); } catch { /* shown */ } } } }, "Make a code")), codeOut] : null,
    un.used?.length ? h("p", { class: "mut" }, "Used on the phone: " + un.used.slice(-3).map((u) => `${ago(u[0])} (${u[1]}, ${u[2]} min)`).join("; ") + (un.fails ? `. ${un.fails} wrong tries.` : "")) : un.fails ? h("p", { class: "mut" }, `${un.fails} wrong tries on the phone.`) : null, stUn.el);
  // the contacts the parent keeps for this phone: edited here, saved all at once
  const stCt = status(), ctRows = h("div", {}), ctDraft = (v.contacts ?? []).map((c) => ({ ...c, numbers: [...c.numbers] }));
  const ctRow = (c) => {
    const nm = h("input", { value: c.name ?? "", placeholder: "Name", autocomplete: "off", "aria-label": "Name", on: { input: (e) => (c.name = e.target.value) } });
    const n1 = h("input", { type: "tel", value: c.numbers[0] ?? "", placeholder: "Number", autocomplete: "off", "aria-label": "Number", on: { input: (e) => (c.numbers[0] = e.target.value) } });
    return h("div", { class: "card" }, h("div", { class: "row" }, nm, n1),
      h("label", { class: "chk" }, check(c.fixed !== false, (x) => (c.fixed = x)), h("span", {}, "The child cannot change or delete it")),
      h("label", { class: "chk" }, check(!!c.emergency, (x) => (c.emergency = x)), h("span", {}, "Emergency contact (can be rung from the lock screen)")),
      h("button", { on: { click: () => { ctDraft.splice(ctDraft.indexOf(c), 1); ctDraw(); } } }, "Remove"));
  };
  const ctDraw = () => ctRows.replaceChildren(...(ctDraft.length ? ctDraft.map(ctRow) : [h("p", { class: "mut" }, "None yet.")]));
  ctDraw();
  const ctFile = h("input", { type: "file", accept: ".vcf,text/vcard", "aria-label": "Import a contacts file", on: { change: async (e) => {
    const file = e.target.files?.[0]; if (!file) return;
    const found = parseVcards(await file.text()), have = new Set(ctDraft.flatMap((c) => c.numbers.map(numberKey)));
    const fresh = found.filter((c) => !c.numbers.some((n) => have.has(numberKey(n))));
    ctDraft.push(...fresh.map((c) => ({ ...c, fixed: false, emergency: false }))); ctDraw(); stCt("ok", `${fresh.length} added from the file. Remove any you do not want, then Save.`); e.target.value = "";
  } } });
  const onPhone = addedOnPhone(v.contacts, v.phone_contacts);
  const contactsSec = sec("Contacts", h("p", { class: "mut" }, "Contacts you keep here appear on the phone at its next check-in. The child can also add their own on the phone."),
    ctRows,
    h("div", { class: "row" }, h("button", { on: { click: () => { ctDraft.push({ name: "", numbers: [""], fixed: true, emergency: false }); ctDraw(); } } }, "Add a contact"),
      h("button", { class: "pri", on: { click: () => act("/contacts", { contacts: ctDraft }, stCt, "Saved. The phone gets them at its next check-in.").then(redraw, () => {}) } }, "Save")),
    field("Import from a contacts file (.vcf)", ctFile, "Export it from your phone or your mail account. Imported ones can be changed on the phone unless you tick otherwise."),
    stCt.el,
    v.phone_contacts == null ? h("p", { class: "mut" }, "The phone's own contacts show here once it has the newest app and has checked in.")
      : h("div", {}, h("h3", {}, "Added on the phone"), onPhone.length ? h("ul", {}, ...onPhone.map(([name, n]) => h("li", {}, `${name}: ${n}`))) : h("p", { class: "mut" }, "None.")));
  const servicePages = {
    whatsapp: { title: "WhatsApp", on: !!st0.wa?.linked, state: st0.wa?.linked ? "Linked to WhatsApp" : "Not linked yet", body: () => [whatsapp] },
    unlock: { title: "Unlock code", on: !!v.unlock?.on, state: v.unlock?.on ? "On" : "Off", body: () => [unlockSec] },
    contacts: { title: "Contacts", on: (v.contacts?.length ?? 0) > 0, state: v.contacts?.length ? `${v.contacts.length} from you` : "None from you yet", body: () => [contactsSec] },
    wake: { title: "Wake by text", on: !!v.wake?.on, state: v.wake?.on ? `On for +${v.wake.number}` : "Off", body: () => [wakeSec] },
    email: { title: "Email", on: !!v.email, state: v.email ? `Account ${v.email.address}` : "No email account yet", body: () => [emailSec] },
    calendars: { title: "Calendars", on: calendars > 0, state: calendars ? `${calendars} shown on the phone` : "None yet", body: () => [calSec] },
    music: { title: "Music", on: sp.connected || stations > 0, state: `${sp.connected ? "Spotify connected" : "Spotify not connected"} · ${stations ? `${stations} radio ${stations === 1 ? "station" : "stations"}` : "built-in UK radio list"}`, body: () => [spotify, radioSec] },
    weather: { title: "Weather", on: !!placed, state: placed ? `Place set: ${placed.lat}, ${placed.lon}` : "No weather place", body: () => [weather] },
  };
  const servicesContent = () => {
    if (Object.hasOwn(servicePages, sub)) { const s = servicePages[sub]; return [pageHead(s.title, "services"), ...s.body()]; }
    return [pageHead(AREAS.services, ""), linkLine, ...Object.entries(servicePages).map(([key, s]) => h("div", { class: "card svc" },
      h("div", { class: "pbody" }, h("strong", {}, s.title), h("div", { class: "mut" }, s.state)),
      h("button", { class: s.on ? "" : "pri", on: { click: () => to(`services/${key}`) } }, s.on ? "Edit" : "Set up"))), ];
  };

  // ---- what is still to set up (until the parent dismisses it), on the home screen ----------------------------------------------
  const todo = [];
  if (!Object.values(v.week ?? {}).some((d) => d?.length)) todo.push(["Timetable", "timetable", "Add the school and night times."]);
  if (!st0.wa?.linked) todo.push(["WhatsApp", "whatsapp", "Link the child's WhatsApp."]);
  if (!v.email) todo.push(["Email", "email", "Add the child's mail account."]);
  if (!v.calendars?.length) todo.push(["Calendars", "calendars", "Add the family calendars."]);
  let hideTodo = false; try { hideTodo = localStorage.getItem("pgTodoHidden") === "1"; } catch { /* private mode */ }
  const todoCard = todo.length && !hideTodo ? h("div", { class: "card" }, h("strong", {}, "Still to set up"), h("p", { class: "mut" }, "Optional, any time:"), ...todo.map(([name, tab, text]) => h("div", { class: "row" }, h("button", { class: "small", on: { click: () => to(todoArea(tab)) } }, name), h("span", { class: "mut" }, text))),
    h("div", { class: "row" }, h("button", { class: "small", on: { click: () => { try { localStorage.setItem("pgTodoHidden", "1"); } catch { /* private mode */ } todoCard.remove(); } } }, "Hide this"))) : null;

  // ---- the location card (its Track now control is also on the home screen) -----------------------------------------------------
  const whereCard = locationCard({ api, did, view: v, expected: wantsLocation, every: locEvery, name: v.name });

  // ---- which page is showing -------------------------------------------------------------------------------------------------------
  function weatherParts() {
    const place = h("input", { placeholder: "Postcode (AL1 3AB) or town", "aria-label": "Postcode or town", autocomplete: "off" }), placeOut = h("div", {});
    const setPlace = (name, la, lo) => { lat.value = Number(la).toFixed(3); lon.value = Number(lo).toFixed(3); placeOut.replaceChildren(h("p", { class: "ok" }, `${name}: ${lat.value}, ${lon.value}. Press Save to use it.`)); };
    const search = async () => {
      const q = place.value.trim(); if (!q) return; placeOut.replaceChildren(h("p", { class: "mut" }, "Looking..."));
      try {
        if (/^[A-Za-z]{1,2}\d[A-Za-z\d]?\s*\d[A-Za-z]{2}$/.test(q)) {   // a UK postcode: postcodes.io, asked from this browser
          const r = await fetch("https://api.postcodes.io/postcodes/" + encodeURIComponent(q.replace(/\s+/g, ""))), j = await r.json(); if (!r.ok || !j.result) throw new Error("That postcode was not found.");
          return setPlace(`${j.result.postcode} (${j.result.admin_district ?? j.result.region ?? "UK"})`, j.result.latitude, j.result.longitude);
        }
        const r = await fetch("https://geocoding-api.open-meteo.com/v1/search?count=6&language=en&format=json&name=" + encodeURIComponent(q)), j = await r.json(); if (!j.results?.length) throw new Error("No place found. Try a postcode or a bigger town nearby.");
        placeOut.replaceChildren(h("p", { class: "mut" }, "Pick the right one:"), ...j.results.map((x) => h("div", { class: "row" }, h("button", { on: { click: () => setPlace([x.name, x.admin1, x.country].filter(Boolean).join(", "), x.latitude, x.longitude) } }, [x.name, x.admin1, x.country].filter(Boolean).join(", ")))));
      } catch (e) { placeOut.replaceChildren(h("p", { class: "bad" }, e.message)); }
    };
    place.addEventListener("keydown", (e) => { if (e.key === "Enter") search(); });
    return [h("div", { class: "row" }, place, h("button", { on: { click: search } }, "Find")), placeOut,
      h("p", { class: "mut" }, "Your browser looks the postcode up on postcodes.io (towns on Open-Meteo); nothing goes through your companion. The place is stored to about 100 m."),
      h("details", {}, h("summary", {}, "Or type the coordinates"), h("div", { class: "row" }, lat, lon)),
      h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => patchChild({ location: lat.value && lon.value ? { lat: Number(lat.value), lon: Number(lon.value) } : null }, stLoc, "Saved.") } }, "Save"), h("button", { on: { click: () => patchChild({ location: null }, stLoc, "Cleared.") } }, "No weather")), stLoc.el, v.location ? h("p", { class: "mut" }, `Now: ${v.location.lat}, ${v.location.lon}`) : null];
  }
  const linkLine = h("p", { class: "mut" }, "Apps to install (the app store, WhatsApp, Spotify): ", h("a", { href: "#devices", on: { click: (e) => { e.preventDefault(); to("apps/add"); } } }, "Apps, Add apps"));
  const home = [alertEl, tiles, facts, quick(), areas, todoCard];
  const pages = {
    mode: [pageHead(AREAS.mode, ""), right],
    location: [pageHead(AREAS.location, ""), whereCard, histSec],
    screen: [pageHead(AREAS.screen, ""), usage],
    battery: [pageHead(AREAS.battery, ""), battery],
    software: [pageHead(AREAS.software, ""), coreEl],
  };
  let content;
  if (top === "apps") content = sub === "add" ? addPage : sub === "overnight" ? overnightPage : sub ? appPage(sub) : appsPage;
  else if (top === "rules") content = rulesContent();
  else if (top === "services") content = servicesContent();
  else if (top === "phone") content = phoneContent();
  else content = pages[top] ?? home;
  app.replaceChildren(...content.filter(Boolean));
  if (top === "software" && coreBusy) refreshCore();
}
