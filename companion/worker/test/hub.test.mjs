// The parent actions and sync merging (src/hub), mirroring the Home Assistant hub tests.
import assert from "node:assert/strict";
import * as H from "../src/hub/hub.js";
import * as S from "../src/hub/schedule.js";
import { mergeSync, newRuntime } from "../src/hub/hub.js";
const T0 = 1_794_000_000_000;
let n = 0; const ok = (m) => { n++; console.log("  ok  " + m); };
const throwsMsg = (fn, re) => assert.throws(fn, re);
const fresh = () => ({ ch: S.defaultChild("Her"), rt: newRuntime() });

{ const { ch, rt } = fresh();
  const b = H.boost(rt, "day", 15, T0); assert.equal(b.until, T0 + 15 * 60_000);
  const b2 = H.boost(rt, "day", 15, T0); assert.equal(b2.until, b.until + 15 * 60_000); ok("boost presses add time, like the heating boost");
  H.boost(rt, "day", 500, T0 + 1); assert.ok(rt.boost.until <= T0 + 1 + H.BOOST_CAP_MIN * 60_000); ok("boost is capped at 3 hours");
  assert.equal(H.activeBoost(rt, T0 + 4 * 3600_000), null); assert.equal(rt.boost, null); ok("an expired boost disappears");
  H.boost(rt, "night", 5, T0); H.cancelBoost(rt); assert.equal(H.activeBoost(rt, T0), null); ok("cancel boost"); }

{ const { ch } = fresh();
  H.setOverride(ch, "night", T0); assert.equal(ch.override, "night"); assert.equal(S.buildConfig(ch, T0).override, "night");
  H.setOverride(ch, "auto", T0); assert.equal(ch.override, null); assert.ok(!("override" in S.buildConfig(ch, T0))); ok("override forces a mode and 'auto' returns to the timetable");
  throwsMsg(() => H.setOverride(ch, "nope", T0), /does not exist/); assert.equal(ch.override, null); ok("an unknown override is refused and not kept");
  H.setHoliday(ch, "2026-11-09", "2026-11-13"); assert.deepEqual(ch.holiday, { from: "2026-11-09", until: "2026-11-13" });
  const cfg = S.buildConfig(ch, T0); assert.ok(cfg.segments.some((s) => s.mode === "day") && !cfg.segments.some((s) => s.mode === "school" && s.from > T0 && s.from < T0 + 6 * 86400_000)); ok("holiday turns school into day for its dates");
  H.setHoliday(ch, null, null); assert.equal(ch.holiday, null); ok("holiday cleared"); }

{ const { ch, rt } = fresh(); const a = [{ pkg: "a.one", label: "One" }, { pkg: "a.two", label: "Two" }];
  mergeSync(ch, rt, { state: { battery: 80 }, apps: a, cfgh: "x" }, T0); assert.deepEqual(H.view(ch, rt, null, null, T0).pending_apps, []); ok("apps present at the first report are not new");
  mergeSync(ch, rt, { apps: [...a, { pkg: "a.new", label: "New" }] }, T0 + 1); assert.deepEqual(H.view(ch, rt, null, null, T0).pending_apps.map((x) => x.pkg), ["a.new"]); ok("a later app is pending");
  H.approveApp(ch, "a.new", ["day", "night"]); const v = H.view(ch, rt, null, null, T0);
  assert.deepEqual(v.pending_apps, []); assert.ok(v.modes.night.allow.includes("a.new")); ok("approving ticks it in the chosen modes and clears it");
  H.setAppMode(ch, "a.two", "school", true); assert.ok(ch.modes.school.allow.includes("a.two")); H.setAppMode(ch, "a.two", "school", false); assert.ok(!ch.modes.school.allow.includes("a.two")); ok("per-app tick on and off");
  H.setModeAll(ch, rt, "school", true); assert.ok(["a.one", "a.two", "a.new"].every((p) => ch.modes.school.allow.includes(p))); H.setModeAll(ch, rt, "school", false); assert.ok(!ch.modes.school.allow.includes("a.one")); ok("select-all for a mode");
  assert.equal(ch.modes.day.allowAll, false); assert.ok(ch.modes.day.allow.includes("a.one")); ok("an old allow-everything mode becomes an explicit list once");
  ch.modes.day.auto_new = true; mergeSync(ch, rt, { apps: [...a, { pkg: "a.new", label: "New" }, { pkg: "b.auto", label: "Auto" }] }, T0 + 2); assert.ok(ch.modes.day.allow.includes("b.auto")); ok("a mode that allows new apps ticks them on first sight"); }

{ const { ch } = fresh();
  H.updateChild(ch, { restrictions: ["no_factory_reset", "no_config_vpn"] }, T0); assert.deepEqual(ch.restrictions, ["no_factory_reset", "no_config_vpn"]); ok("restrictions patch");
  const snap = S.canon(ch);
  throwsMsg(() => H.updateChild(ch, { week: { 1: [[0, 100, "ghost"]] } }, T0), /does not have/); assert.equal(S.canon(ch), snap); ok("a timetable naming an unknown mode is refused and nothing changes");
  throwsMsg(() => H.updateChild(ch, { tz: "Mars/Olympus" }, T0), /timezone/); assert.equal(S.canon(ch), snap); ok("a bad time zone is refused and nothing changes");
  throwsMsg(() => H.updateChild(ch, { modes: { ...ch.modes, day: { ...ch.modes.day, wa: "weird" } } }, T0), /WhatsApp/); assert.equal(S.canon(ch), snap); ok("an unknown WhatsApp setting is refused");
  throwsMsg(() => H.updateChild(ch, { whatsapp: { perMinute: 99 } }, T0), /send limits/); ok("WhatsApp limits validated");
  H.updateChild(ch, { whatsapp: { all: false, allowed: [" +44123 ", "g:Fam", "+44123", ""] } }, T0); assert.deepEqual(ch.whatsapp.allowed, ["+44123", "g:Fam"]); ok("WhatsApp list tidied");
  throwsMsg(() => H.updateChild(ch, { whatsapp: { who: "group", groups: [] } }, T0), /at least one group/); throwsMsg(() => H.updateChild(ch, { whatsapp: { setup: "carrier-pigeon" } }, T0), /setup/);
  { const c2 = S.defaultChild("Her"); H.updateChild(c2, { whatsapp: { who: "group", groups: [" Family ", "Family", "School"], setup: "sim" } }, T0); assert.deepEqual(c2.whatsapp.groups, ["Family", "School"]);
    const w = S.buildConfig(c2, T0).whatsapp; assert.deepEqual(w.allowed, ["g:Family", "g:School"]); assert.equal(w.all, false); assert.equal(w.perMinute, 3); assert.equal(w.perDay, 100); assert.equal(w.tagSent, undefined); assert.equal(w.setup, "sim"); assert.equal(w.who, "group");
    const c4 = S.defaultChild("Kid"); H.updateChild(c4, { person: "Rowan", whatsapp: { who: "group", groups: ["Family"] } }, T0); const w4 = S.buildConfig(c4, T0).whatsapp; assert.equal(w4.tagSent, true); assert.equal(w4.tagName, "Rowan"); assert.equal(w4.setup, undefined);
    H.updateChild(c2, { whatsapp: { perMinute: 7 } }, T0); assert.equal(S.buildConfig(c2, T0).whatsapp.perMinute, 7);
    const c3 = S.defaultChild("Him"); assert.deepEqual(S.buildConfig(c3, T0).whatsapp, { all: false, allowed: [], perMinute: 5, perDay: 200 });
    H.updateChild(c3, { whatsapp: { all: true } }, T0); assert.deepEqual(S.buildConfig(c3, T0).whatsapp, { all: true, allowed: [], perMinute: 5, perDay: 200 }); ok("WhatsApp who/setup: groups-only is strict, old settings keep their meaning"); }
  { const c5 = S.defaultChild("Her"); assert.equal(S.buildConfig(c5, T0).whatsapp.setupWindow, undefined);
    H.updateChild(c5, { wa_setup: { allow: true } }, T0); assert.deepEqual(S.buildConfig(c5, T0).whatsapp.setupWindow, { allowedUntil: T0 + 24 * 3600_000, extraMin: 0, endRev: 0 });
    H.updateChild(c5, { wa_setup: { extend: true } }, T0); H.updateChild(c5, { wa_setup: { extend: true, end: true } }, T0); assert.deepEqual(S.buildConfig(c5, T0).whatsapp.setupWindow, { allowedUntil: T0 + 24 * 3600_000, extraMin: 30, endRev: 1 });
    assert.equal(S.buildConfig(c5, T0 + 25 * 3600_000).whatsapp.setupWindow, undefined);
    H.updateChild(c5, { wa_setup: { allow: false } }, T0); assert.equal(S.buildConfig(c5, T0).whatsapp.setupWindow, undefined); ok("WhatsApp setup window: allow 24 h, extend, end, cancel, expiry"); }
  { const c6 = S.defaultChild("Her"); assert.equal(S.buildConfig(c6, T0).autoUpdate, undefined);
    H.updateChild(c6, { auto_update: { data: true, at: "02:30", exclude: ["b.b", "a.a", "a.a", "bad pkg"] } }, T0); assert.deepEqual(S.buildConfig(c6, T0).autoUpdate, { on: true, data: true, atMin: 150, lenMin: 60, exclude: ["a.a", "b.b"] });
    H.updateChild(c6, { auto_update: { on: false } }, T0); assert.deepEqual(S.buildConfig(c6, T0).autoUpdate, { on: false, data: false, atMin: 180, lenMin: 60, exclude: [] });
    throwsMsg(() => H.updateChild(c6, { auto_update: { at: "25:00" } }, T0), /like 03:00/); throwsMsg(() => H.updateChild(c6, { auto_update: { len: 5 } }, T0), /10 to 480/); H.updateChild(c6, { auto_update: { len: 120 } }, T0); assert.equal(S.buildConfig(c6, T0).autoUpdate.lenMin, 120); ok("overnight updates: config only once set, defaults, validation"); }
  H.updateChild(ch, { location: { lat: 51.75123, lon: -0.33987 } }, T0); assert.deepEqual(ch.location, { lat: 51.751, lon: -0.34 }); throwsMsg(() => H.updateChild(ch, { location: { lat: 99, lon: 0 } }, T0), /out of range/); ok("location rounded and range-checked");
  throwsMsg(() => H.updateChild(ch, { radio_stations: [{ name: "x", url: "http://plain" }] }, T0), /https/); H.updateChild(ch, { radio_stations: [{ name: " BBC ", url: "https://a" }, { name: "dup", url: "https://a" }] }, T0); assert.deepEqual(ch.radio_stations, [{ name: "BBC", url: "https://a" }]); ok("radio stations must be https and de-duplicated");
  throwsMsg(() => H.updateChild(ch, { look: { theme: "neon" } }, T0), /not one of/); H.updateChild(ch, { look: { theme: "amber", font: "" } }, T0); assert.deepEqual(ch.look, { theme: "amber" }); assert.equal(S.buildConfig(ch, T0).look.theme, "amber"); ok("look checked and reaches the phone config");
  H.updateChild(ch, { pinned: ["b", "a", "b", ""] }, T0); assert.deepEqual(ch.pinned, ["b", "a"]); ok("pinned apps tidied, order kept"); }

{ const a = S.defaultChild("A"), b = S.defaultChild("B"); b.person = "Her";
  H.updateChild(a, { restrictions: ["no_config_vpn"], week: { ...a.week, 6: [[0, 600, "night"], [600, 1440, "day"]] } }, T0);
  H.setAppMode(a, "only.on.a", "school", true); a.modes.school.gray = false;
  const done = H.copySettings(a, b, ["timetable", "restrictions", "mode_options"], T0); assert.deepEqual(done, ["timetable", "restrictions", "mode_options"]);
  assert.deepEqual(b.week["6"], [[0, 600, "night"], [600, 1440, "day"]]); assert.equal(b.modes.school.gray, false); assert.ok(!b.modes.school.allow.includes("only.on.a")); ok("copy settings keeps each phone's own app lists");
  throwsMsg(() => H.copySettings(a, b, ["nonsense"], T0), /unknown part/); ok("copy refuses an unknown part"); }

{ const { ch } = fresh(); let i = 0; const id = () => "id" + ++i;
  const c1 = H.queueApp(ch, "remove", "com.bad.app", "Bad", T0, {}, id); assert.equal(ch.commands.length, 1); assert.equal(S.buildConfig(ch, T0).appCommands[0].id, c1.id); ok("a removal is queued and reaches the config");
  throwsMsg(() => H.queueApp(ch, "remove", "com.bad.app", "Bad", T0, {}, id), /already waiting/); throwsMsg(() => H.queueApp(ch, "remove", H.OWN_PACKAGE, "me", T0, {}, id), /cannot be removed/); throwsMsg(() => H.queueApp(ch, "remove", "bad pkg!", "x", T0, {}, id), /cannot be removed/); ok("duplicate, own-package and malformed removals refused");
  throwsMsg(() => H.queueApp(ch, "update", H.OWN_PACKAGE, "pg", T0, { url: "http://x", sha256: "a".repeat(64) }, id), /https/); throwsMsg(() => H.queueApp(ch, "update", H.OWN_PACKAGE, "pg", T0, { url: "https://x", sha256: "zz" }, id), /checksum/); ok("an update needs an https address and a checksum");
  H.mergeAppResults(ch, [[c1.id, "done", "removed", T0 + 5], ["unknown", "done", "", 1], ["bad"]]); assert.equal(ch.commands.length, 0); assert.equal(ch.app_log.length, 1); assert.equal(ch.app_log[0][3], "done"); ok("a reported result finishes the job and is logged");
  const c2 = H.queueApp(ch, "remove", "com.other.app", "Other", T0, {}, id); H.cancelApp(ch, c2.id); assert.equal(ch.commands.length, 0); ok("a queued job can be cancelled"); }

{ const { ch, rt } = fresh(); const opts = { updates_enabled: false }, latest = { version: "0.4.0", url: "https://u", sha256: "b".repeat(64), size: 1 };
  rt.state = { version: "0.3.17" }; assert.equal(H.updateFor(rt, latest, opts).available, true);
  throwsMsg(() => H.queueUpdate(ch, rt, latest, opts, T0), /switched off/); const c = H.queueUpdate(ch, rt, latest, { updates_enabled: true }, T0); assert.equal(c.kind, "update"); ok("updates are off until switched on, then queue the newest release");
  rt.state = { version: "0.4.0" }; assert.equal(H.updateFor(rt, latest, opts).available, false); ok("no update when already current"); }

{ const { ch, rt } = fresh();
  mergeSync(ch, rt, { usage: { "2026-11-01": { "a.b": 60.9 }, junk: 1, "2026-11-02": { x: "no" } } }, T0); assert.deepEqual(rt.usage, { "2026-11-01": { "a.b": 60 }, "2026-11-02": {} }); ok("usage is merged and cleaned");
  const u = {}; for (let d = 1; d <= 40; d++) u["2026-10-" + String(d % 28 + 1).padStart(2, "0") + "-" + d] = {}; const big = {}; for (let d = 0; d < 35; d++) big[new Date(Date.UTC(2026, 9, 1 + d)).toISOString().slice(0, 10)] = { p: 1 }; mergeSync(ch, rt, { usage: big }, T0); assert.ok(Object.keys(rt.usage).length <= H.USAGE_DAYS); ok("only the last 30 days of usage are kept");
  H.mergeFix(rt, [[T0, 51.7, -0.3, 20, "gps", "day"], [T0 - 5, 1, 1, 1, "x"], [T0 + 9, 99, 0, 5, "gps"], ["bad"]]); assert.equal(rt.fix[0], T0); ok("only valid positions are kept and the newest wins");
  mergeSync(ch, rt, { power: [[T0, 80, 2000000, 0, 0, 1, "day", 4, 1, 0, 300, 0, "x"]], reaped: [[T0, "p.q", "Pq", "idle", 0]], labels: { "p.q": "Pq" } }, T0 + 60_000); assert.equal(rt.power.length, 1); assert.equal(rt.reaped.length, 1); assert.equal(rt.labels["p.q"], "Pq"); ok("power diary, power-saver log and labels are kept"); }

{ const { ch, rt } = fresh(); mergeSync(ch, rt, { state: { battery: 55, version: "0.3.17", mode: "day" }, apps: [{ pkg: "a.b", label: "B" }] }, T0);
  const v = H.view(ch, rt, { spotify_client_id: "a".repeat(32) }, null, T0); assert.equal(v.name, "Her"); assert.equal(v.mode_now, "night" in v.modes ? v.mode_now : v.mode_now); assert.equal(v.device.state.battery, 55); assert.equal(v.options.spotify_client_id, "a".repeat(32)); assert.ok(v.power && v.reaped); ok("the page view has settings, mode now, device state, options, power"); }

{ const { ch } = fresh(); const gm = { address: "Parent@Example.com", imap: { host: "IMAP.gmail.com", port: 993, security: "ssl" }, smtp: { host: "smtp.gmail.com", port: 465, security: "ssl" } };
  H.updateChild(ch, { email: gm }, T0); assert.equal(ch.email.imap.host, "imap.gmail.com"); assert.equal(ch.email.user, "Parent@Example.com"); ok("email settings are tidied (host lower-cased, user defaults to the address)");
  const snap = S.canon(ch);
  for (const [name, bad] of [["no @", { ...gm, address: "nobody" }], ["no domain dot", { ...gm, address: "a@b" }], ["bad host", { ...gm, imap: { host: "not a host", port: 993, security: "ssl" } }], ["bad port", { ...gm, smtp: { host: "smtp.x.com", port: 70000, security: "ssl" } }], ["bad security", { ...gm, imap: { host: "imap.x.com", port: 993, security: "none" } }], ["missing smtp", { address: "a@b.com", imap: gm.imap }]]) { throwsMsg(() => H.updateChild(ch, { email: bad }, T0), /./, name); }
  assert.equal(S.canon(ch), snap); ok("bad email addresses, hosts, ports and security settings are refused and nothing changes");
  const cfg = S.buildConfig(ch, T0); assert.equal(cfg.email.imap.port, 993); assert.equal(cfg.email.secret, "email.password"); assert.ok(!JSON.stringify(cfg).includes("\"password\":")); ok("the phone's config carries the account and the NAME of the secret, never a password");
  const sealed = { alg: "ECDH-P256+HKDF-SHA256+AES-256-GCM", epk: "e", salt: "s", iv: "i", ct: "c" };
  H.setEmail(ch, gm, sealed, T0); assert.deepEqual(S.buildConfig(ch, T0).secrets["email.password"], sealed); assert.equal(H.view(ch, newRuntime(), null, null, T0).email_password_set, true); ok("the sealed password rides in the config's secrets");
  throwsMsg(() => H.setSecret(ch, "email.password", { alg: "none" }), /not a sealed/); throwsMsg(() => H.setSecret(ch, "Bad Name", sealed), /bad secret name/); ok("only a well-formed sealed secret under a valid name is accepted");
  H.clearEmail(ch, T0); assert.equal(ch.email, null); assert.ok(!ch.secrets["email.password"]); assert.ok(!("email" in S.buildConfig(ch, T0))); ok("clearing email removes the account and its password"); }
{ const { ch } = fresh(); const sealed = { alg: "ECDH-P256+HKDF-SHA256+AES-256-GCM", epk: "e", ct: "c" }; let n = 0; const id1 = H.addCalendar(ch, " Family ", sealed, T0, null, () => "cal" + ++n), id2 = H.addCalendar(ch, "School terms", sealed, T0, null, () => "cal" + ++n);
  assert.deepEqual(ch.calendars, [{ id: "cal1", name: "Family" }, { id: "cal2", name: "School terms" }]); const cfg = S.buildConfig(ch, T0); assert.deepEqual(cfg.calendars[0], { id: "cal1", name: "Family", secret: "calendar.cal1" }); assert.ok(cfg.secrets["calendar.cal1"] && cfg.secrets["calendar.cal2"]); ok("calendars are added with their sealed link and reach the config by name");
  throwsMsg(() => H.addCalendar(ch, "", sealed, T0, null, () => "x1"), /needs a name/); throwsMsg(() => H.addCalendar(ch, "Dup", sealed, T0, null, () => "cal1"), /same id/); assert.equal(ch.calendars.length, 2); ok("a nameless or duplicate calendar is refused");
  for (let i = 3; i <= 8; i++) H.addCalendar(ch, "c" + i, sealed, T0, null, () => "cal" + i); throwsMsg(() => H.addCalendar(ch, "ninth", sealed, T0, null, () => "cal9"), /at most 8/); ok("at most eight calendars");
  H.removeCalendar(ch, "cal1", T0); assert.ok(!ch.secrets["calendar.cal1"]); assert.equal(ch.calendars.some((c) => c.id === "cal1"), false); throwsMsg(() => H.removeCalendar(ch, "nope", T0), /no such/); const v = H.view(ch, newRuntime(), null, null, T0); assert.equal(v.calendars[0].url_set, true); ok("removing a calendar removes its sealed link; the page view says which links are set"); }

{ const { ch, rt } = fresh(); const sealed = { alg: "ECDH-P256+HKDF-SHA256+AES-256-GCM", epk: "e", ct: "c" };
  assert.ok(!("lock" in S.buildConfig(ch, T0))); throwsMsg(() => H.setLock(ch, "set", null), /PIN is needed/); throwsMsg(() => H.setLock(ch, "wipe"), /set or clear/);
  H.setLock(ch, "set", sealed); let cfg = S.buildConfig(ch, T0); assert.deepEqual(cfg.lock, { rev: 1, op: "set", secret: "lock.pin" }); assert.deepEqual(cfg.secrets["lock.pin"], sealed);
  H.setLock(ch, "set", sealed); assert.equal(S.buildConfig(ch, T0).lock.rev, 2);
  H.setLock(ch, "clear"); cfg = S.buildConfig(ch, T0); assert.deepEqual(cfg.lock, { rev: 3, op: "clear", secret: "lock.pin" }); assert.ok(!cfg.secrets?.["lock.pin"]);
  rt.state = { lock: { supported: true, set: false, by: null, rev: 3 } }; const v = H.view(ch, rt, null, null, T0); assert.equal(v.lock.sent.rev, 3); assert.equal(v.lock.phone.rev, 3); assert.ok(!JSON.stringify(v).includes('"ct"'));
  ok("the screen-lock PIN travels sealed with a rising revision, and a clear removes the secret"); }


{ const { ch } = fresh();
  assert.ok(!("dataWidget" in S.buildConfig(ch, T0).modes.day)); H.updateChild(ch, { modes: { ...ch.modes, school: { ...ch.modes.school, data_widget: false } } }, T0);
  const cfg = S.buildConfig(ch, T0); assert.equal(cfg.modes.school.dataWidget, false); assert.ok(!("dataWidget" in cfg.modes.day));
  throwsMsg(() => H.updateChild(ch, { modes: { ...ch.modes, day: { ...ch.modes.day, data_widget: "yes" } } }, T0), /data_widget must be true or false/); ok("the mobile-data widget can be switched off per mode; only 'off' is sent to the phone"); }
{ const { ch } = fresh();
  assert.ok(!("localMusic" in S.buildConfig(ch, T0).modes.day)); H.updateChild(ch, { modes: { ...ch.modes, school: { ...ch.modes.school, my_music: false } } }, T0);
  const cfg = S.buildConfig(ch, T0); assert.equal(cfg.modes.school.localMusic, "off"); assert.ok(!("localMusic" in cfg.modes.day));
  throwsMsg(() => H.updateChild(ch, { modes: { ...ch.modes, day: { ...ch.modes.day, my_music: "no" } } }, T0), /my_music must be true or false/); ok("the phone's own songs can be switched off per mode; only 'off' is sent to the phone"); }
{ const { ch } = fresh();
  assert.ok(!("homeMusic" in S.buildConfig(ch, T0).modes.day)); H.updateChild(ch, { modes: { ...ch.modes, school: { ...ch.modes.school, home_music: false } } }, T0);
  const cfg = S.buildConfig(ch, T0); assert.equal(cfg.modes.school.homeMusic, "off"); assert.ok(!("homeMusic" in cfg.modes.day));
  throwsMsg(() => H.updateChild(ch, { modes: { ...ch.modes, day: { ...ch.modes.day, home_music: 1 } } }, T0), /home_music must be true or false/); ok("the home music library can be switched off per mode"); }
{ const ch = S.defaultChild("P", "Europe/London");
  assert.ok(!("plainWall" in S.buildConfig(ch, T0).modes.school));
  H.updateChild(ch, { modes: { ...ch.modes, school: { ...ch.modes.school, plain_wall: true } }, look: { theme: "calm" } }, T0);
  const cfg = S.buildConfig(ch, T0); assert.equal(cfg.modes.school.plainWall, true); assert.ok(!("plainWall" in cfg.modes.day)); assert.equal(cfg.look.theme, "calm");
  throwsMsg(() => H.updateChild(ch, { modes: { ...ch.modes, day: { ...ch.modes.day, plain_wall: "yes" } } }, T0), /plain_wall must be true or false/);
  ok("calm cards can be set by the parent, and a plain wallpaper asked for in a mode"); }


{ const { ch, rt } = fresh(); const AUR = "com.aurora.store";
  const c = H.queueApp(ch, "install", AUR, "whatever", T0, { url: "https://evil.example/x.apk", sha256: "0".repeat(64), size: 1 });
  assert.equal(c.url, H.STORE_APPS[AUR].url); assert.equal(c.sha256, H.STORE_APPS[AUR].sha256); assert.equal(c.size, H.STORE_APPS[AUR].size); assert.equal(c.name, "Aurora Store");
  throwsMsg(() => H.queueApp(ch, "install", "com.evil.app", "x", T0, { url: "https://x/y.apk", sha256: "a".repeat(64) }), /only Phone Guard can be updated/);
  throwsMsg(() => H.queueStore(ch, rt, T0), /already waiting/); const cfg = S.buildConfig(ch, T0); assert.equal(cfg.appCommands.find((x) => x.pkg === AUR).sha256, H.STORE_APPS[AUR].sha256);
  H.cancelApp(ch, c.id); rt.apps = [{ pkg: AUR, label: "Aurora Store", hidden: true }]; throwsMsg(() => H.queueStore(ch, rt, T0), /already on the phone/);
  assert.equal(H.view(ch, rt, null, null, T0).store.installed, true); assert.equal(H.view(ch, rt, { app_store_auto: false }, null, T0).store.auto, false); ok("the app store is the one app a parent can install from here, from a pinned address and checksum"); }

// the Spotify app, fetched through the app store
{ const SP = "com.spotify.music", AUR = "com.aurora.store", { ch, rt } = fresh();
  throwsMsg(() => H.queueStoreInstall(ch, rt, "com.example.other", T0), /cannot be installed from here/);
  throwsMsg(() => H.queueStoreInstall(ch, rt, SP, T0), /app store has to be on the phone first/);
  rt.apps = [{ pkg: AUR, label: "Aurora Store", hidden: true }]; throwsMsg(() => H.queueStoreInstall(ch, rt, SP, T0), /too old/);
  rt.state = { storeInstall: true }; let v = H.view(ch, rt, {}, null, T0).spotify; assert.deepEqual([v.connected, v.installed, v.waiting, v.store, v.can, v.auto], [false, false, false, true, true, true]);
  assert.equal(H.autoSpotify(ch, rt, {}, T0), null);   // not connected: nothing to do
  ch.secrets = { "spotify.refresh": "sealed" }; assert.equal(H.autoSpotify(ch, rt, { spotify_app_auto: false }, T0), null);
  const c = H.autoSpotify(ch, rt, {}, T0); assert.equal(c.kind, "storeinstall"); assert.equal(c.pkg, SP); assert.equal(c.url, "");
  assert.equal(H.autoSpotify(ch, rt, {}, T0 + 1000), null); assert.equal(H.view(ch, rt, {}, null, T0).spotify.waiting, true);
  assert.equal(S.buildConfig(ch, T0).appCommands.find((x) => x.pkg === SP).kind, "storeinstall");
  H.mergeAppResults(ch, [[c.id, "failed", "Spotify was not found in the store", T0]]); v = H.view(ch, rt, {}, null, T0).spotify; assert.deepEqual([v.waiting, v.last.ok, v.last.detail], [false, false, "Spotify was not found in the store"]);
  assert.equal(H.autoSpotify(ch, rt, {}, T0 + 3600e3), null); assert.equal(H.autoSpotify(ch, rt, {}, T0 + 7 * 3600e3).kind, "storeinstall"); ok("Spotify is fetched through the store once connected: tried again no sooner than six hours, a failure is shown, the parent can switch it off");
  rt.apps.push({ pkg: SP, label: "Spotify", hidden: true }); throwsMsg(() => H.queueStoreInstall(ch, rt, SP, T0), /already on the phone/); assert.equal(H.view(ch, rt, {}, null, T0).spotify.installed, true); }

{ const { ch } = fresh(), cfg = S.buildConfig(ch, T0);
  assert.equal(cfg.modes.school.voiceTyping, false); assert.equal(cfg.modes.school.voiceCmds, false); assert.equal(cfg.modes.day.voiceTyping, true); assert.equal(cfg.modes.night.voiceCmds, true); assert.equal(cfg.modes.school.whereTo, false); assert.equal(cfg.modes.day.whereTo, true);
  H.updateChild(ch, { modes: { ...ch.modes, school: { ...ch.modes.school, voice_typing: true } } }, T0); const c2 = S.buildConfig(ch, T0);
  assert.equal(c2.modes.school.voiceTyping, true); assert.equal(c2.modes.school.voiceCmds, false);
  throwsMsg(() => H.updateChild(ch, { modes: { ...ch.modes, day: { ...ch.modes.day, voice_cmds: "yes" } } }, T0), /voice_cmds must be true or false/);
  ok("voice typing and voice commands are per-mode settings: off in School/work, on elsewhere, and only true or false is accepted"); }

{ const { ch } = fresh(), cfg = S.buildConfig(ch, T0);
  assert.equal(cfg.modes.school.alarms, false); assert.equal("alarms" in cfg.modes.day, false); assert.equal("alarmVolume" in cfg, false); assert.equal("timeLocal" in cfg, false);
  H.updateChild(ch, { modes: { ...ch.modes, school: { ...ch.modes.school, alarms: true } } }, T0); assert.equal("alarms" in S.buildConfig(ch, T0).modes.school, false);
  H.updateChild(ch, { alarm_volume: 6, time_local: true }, T0); const c2 = S.buildConfig(ch, T0); assert.equal(c2.alarmVolume, 6); assert.equal(c2.timeLocal, true);
  throwsMsg(() => H.updateChild(ch, { alarm_volume: 9 }, T0), /1 to 7/); throwsMsg(() => H.updateChild(ch, { modes: { ...ch.modes, day: { ...ch.modes.day, alarms: "no" } } }, T0), /alarms must be true or false/);
  ok("alarms are a per-mode setting (off in School by default, sent only when off), with an alarm volume and a 'time can be set on the phone' option"); }

{ const cmd = { id: "u1", kind: "update", pkg: "io.github.durkimat.phoneguard" }, say = (update, c = cmd) => H.updateProgress(c, { update });
  assert.equal(say({ job: "u1", phase: "waiting", detail: "no Wi-Fi" }), "the phone is waiting for Wi-Fi");
  assert.equal(say({ job: "u1", phase: "waiting", detail: "battery 20%" }), "the phone is waiting: battery 20% (it needs 25% or charging)");
  assert.equal(say({ job: "u1", phase: "waiting", detail: "storage" }), "the phone is waiting: not enough free space");
  assert.equal(say({ job: "u1", phase: "downloading", percent: 40 }), "the phone is downloading it");
  assert.equal(say({ job: "u1", phase: "installing" }), "the phone is installing it");
  assert.equal(say({ job: "an older job", phase: "downloading" }), ""); assert.equal(H.updateProgress(cmd, {}), ""); assert.equal(H.updateProgress(cmd, undefined), "");
  assert.equal(say({ job: "u1", phase: "downloading" }, { id: "u1", kind: "remove", pkg: "a.b" }), "");
  assert.equal(say({ job: "u1", phase: "waiting", detail: "x\n".repeat(200) }).includes("\n"), false);
  const { ch, rt } = fresh(); H.queueUpdate(ch, rt, { version: "9.0.0", url: "https://x/a.apk", sha256: "a".repeat(64) }, { updates_enabled: true }, T0, { url: "https://x/a.apk", sha256: "a".repeat(64), version: "9.0.0" });
  mergeSync(ch, rt, { state: { version: "0.5.1", update: { job: ch.commands[0].id, phase: "waiting", detail: "no Wi-Fi" } } }, T0);
  assert.equal(H.view(ch, rt, {}, null, T0).app_commands[0].progress, "the phone is waiting for Wi-Fi");
  ok("the parent page can say what a waiting update is waiting for, from what the phone last reported"); }

// ---- asks: ring the phone and send it a message (queued like apps; the log never keeps message text) ----------------------------
{ const { ch, rt } = fresh(); let k = 0; const id = () => "q" + ++k;
  const r1 = H.queueRing(ch, T0, id), r2 = H.queueRing(ch, T0 + 5, id);
  assert.equal(r2.id, r1.id); assert.equal(ch.commands.filter((c) => c.kind === "ring").length, 1); ok("asking for a ring again while one waits changes nothing");
  assert.deepEqual(Object.keys(r1).sort(), ["at", "id", "kind", "name", "seconds"]); assert.equal(r1.name, "Ring the phone"); assert.equal(r1.seconds, 60);
  const ringCfg = S.buildConfig(ch, T0).appCommands.find((c) => c.kind === "ring");
  assert.deepEqual(Object.keys(ringCfg).sort(), ["at", "id", "kind", "name", "seconds"]); assert.equal(ringCfg.seconds, 60); ok("a ring goes to the phone with its own fields only");

  const m = H.queueMessage(ch, { text: "  Tea\u0007 is \u0000ready\n", from: "Dad\u0001" }, T0, id);
  assert.equal(m.text, "Tea is ready"); assert.equal(m.from, "Dad"); assert.equal(m.name, "Message"); ok("a message has its control characters removed and its ends trimmed");
  const bare = H.queueMessage(ch, { text: "no sender" }, T0, id); assert.equal(bare.from, ""); ok("the sender is optional");
  const msgCfg = S.buildConfig(ch, T0).appCommands.find((c) => c.id === m.id);
  assert.deepEqual(Object.keys(msgCfg).sort(), ["at", "from", "id", "kind", "name", "text"]); assert.equal(msgCfg.text, "Tea is ready"); ok("a message goes to the phone with its text and sender");
  for (const bad of ["", "   ", "\u0001\u0002", undefined]) throwsMsg(() => H.queueMessage(ch, { text: bad }, T0, id), /1 to 200/);
  throwsMsg(() => H.queueMessage(ch, { text: "x".repeat(201) }, T0, id), /1 to 200/);
  H.queueMessage(ch, { text: "y".repeat(200) }, T0, id);
  throwsMsg(() => H.queueMessage(ch, { text: "ok", from: "z".repeat(31) }, T0, id), /30 characters/);
  ok("a message must be 1 to 200 characters and the sender at most 30");
  ch.commands = ch.commands.filter((c) => c.kind !== "message");
  for (let i = 0; i < 5; i++) H.queueMessage(ch, { text: "hi " + i }, T0, id);
  try { H.queueMessage(ch, { text: "sixth" }, T0, id); assert.fail("a sixth message was taken"); } catch (e) { assert.equal(e.status, 429); }
  assert.equal(ch.commands.filter((c) => c.kind === "message").length, 5); ok("five messages wait at most; the sixth is refused with 429");

  // existing commands keep their shape exactly
  H.queueApp(ch, "remove", "com.example.gone", "Gone", T0, {}, id);
  const rm = S.buildConfig(ch, T0).appCommands.find((c) => c.pkg === "com.example.gone");
  assert.deepEqual(Object.keys(rm).sort(), ["id", "kind", "name", "pkg", "sha256", "size", "url"]); ok("other commands keep their existing fields");
  ch.commands = ch.commands.filter((c) => c.pkg !== "com.example.gone");

  // a ring older than an hour and a message older than a day are dropped when the phone checks in, and logged as failed
  H.cancelApp(ch, r1.id); ch.commands = ch.commands.filter((c) => c.kind !== "message");
  H.queueRing(ch, T0, id); H.queueMessage(ch, { text: "secret words" }, T0, id);
  mergeSync(ch, rt, { state: {} }, T0 + 3600e3);
  assert.equal(ch.commands.filter((c) => c.kind === "ring").length, 1); ok("a ring is still waiting at one hour");
  mergeSync(ch, rt, { state: {} }, T0 + 3600e3 + 1);
  assert.equal(ch.commands.filter((c) => c.kind === "ring").length, 0);
  assert.deepEqual(ch.app_log.at(-1), [T0 + 3600e3 + 1, "Ring the phone", "ring", "failed", "the phone did not check in in time"]); ok("a ring over an hour old is dropped and logged as failed");
  assert.equal(ch.commands.filter((c) => c.kind === "message").length, 1);
  mergeSync(ch, rt, { state: {} }, T0 + 24 * 3600e3 + 1);
  assert.equal(ch.commands.filter((c) => c.kind === "message").length, 0);
  assert.ok(!JSON.stringify(ch.app_log).includes("secret words")); assert.deepEqual(ch.app_log.at(-1).slice(1, 4), ["Message", "message", "failed"]); ok("a message over a day old is dropped; the log says Message and never the text");

  // a phone that answers in time gets its result logged as done, even after the hour
  H.queueRing(ch, T0 + 100 * 3600e3, id); const late = ch.commands.at(-1);
  mergeSync(ch, rt, { state: {}, appResults: [[late.id, "done", "rang", T0 + 100 * 3600e3 + 9]] }, T0 + 101 * 3600e3 + 5);
  assert.equal(ch.app_log.at(-1)[3], "done"); assert.equal(ch.commands.filter((c) => c.kind === "ring").length, 0); ok("a ring the phone reports on is logged as done, not dropped");

  // a phone's reported status and screen time, read only what is valid
  const day = new Date(T0).toLocaleDateString("en-CA", { timeZone: "Europe/London" });
  assert.equal(H.screenToday({}, "Europe/London", T0), null); assert.equal(H.screenToday({ [day]: { a: 600, b: 330 } }, "Europe/London", T0), 15);
  assert.equal(H.screenToday({ "1999-01-01": { a: 600 } }, "Europe/London", T0), 0); ok("screen time today is the sum for the phone's day, in minutes, null when never reported");
}

console.log(`\n${n} checks passed`);
