// The Apps page's model (src/page/apps-model.js): rows, mode groups, and the values each app page saves.
import assert from "node:assert/strict";
import { appRows, appGroups, storePackages, toggleList, overnightSettings, overnightHandles, overnightWith, letterOf } from "../src/page/apps-model.js";

let n = 0; const ok = (name) => { n++; console.log("  ok  " + name); };
const modes = [{ id: "day", name: "Day" }, { id: "school", name: "School" }, { id: "night", name: "Night" }];
const apps = [{ pkg: "com.spotify.music", label: "Spotify" }, { pkg: "com.android.dialer", label: "Phone" }, { pkg: "com.duo", label: "" }];
const allowedSet = { day: ["com.android.dialer", "com.spotify.music"], school: ["com.android.dialer"], night: [] };
const allowed = (m, pkg) => allowedSet[m].includes(pkg);

// letters and rows
assert.equal(letterOf("spotify"), "S"); assert.equal(letterOf(""), "?"); assert.equal(letterOf("  Édith"), "É"); ok("avatar letter is the first character, upper case");
const rows = appRows({ apps, modes, allowed, storePkgs: new Set(["com.spotify.music"]) });
assert.deepEqual(rows.map((r) => r.label), ["com.duo", "Phone", "Spotify"]); ok("rows are sorted by name, and an app with no label shows its package name");
assert.equal(rows[2].store, true); assert.equal(rows[1].store, false); ok("only apps the store installed get the store note");
assert.deepEqual(rows[2].modes.map((m) => [m.id, m.on]), [["day", true], ["school", false], ["night", false]]); ok("each row has one allowed/not entry per mode");
assert.equal(rows[2].pkg, "com.spotify.music"); ok("rows keep the package for the app page");

// groups under a mode filter
assert.equal(appGroups(rows, "all", modes).length, 1); assert.equal(appGroups(rows, "all", modes)[0].title, null); ok("All is one group with no heading");
const day = appGroups(rows, "day", modes);
assert.deepEqual(day.map((g) => g.title), ["Allowed in Day (2)", "Not allowed in Day (1)"]); ok("a mode filter splits allowed first, then the rest, with counts");
assert.equal(appGroups(rows, "night", modes).length, 1); ok("a group with no apps is left out");
assert.deepEqual(appGroups([], "day", modes), []); ok("no apps gives no groups");
assert.equal(appGroups(rows, "bogus", modes)[0].title, null); ok("an unknown filter is treated as All");

// the store note
assert.deepEqual([...storePackages([{ pkg: "com.a" }, { pkg: "" }, null], true)].sort(), ["com.a", "com.aurora.store"]); ok("store apps are the overnight updater's list, plus Aurora when it is on the phone");

// list settings: the whole list is rewritten, sorted, without duplicates
assert.deepEqual(toggleList(["b", "a"], "c", true), ["a", "b", "c"]); ok("switching an app on adds it to a sorted list");
assert.deepEqual(toggleList(["b", "a", "a"], "a", false), ["b"]); ok("switching an app off removes it, and duplicates are dropped");
assert.deepEqual(toggleList(undefined, "x", true), ["x"]); ok("a missing list starts empty");
assert.deepEqual(toggleList(["com.x"], "com.x", true), ["com.x"]); ok("switching on twice is the same as once");

// overnight updates
assert.deepEqual(overnightSettings(null), { on: true, data: false, at: "03:00", len: 60, exclude: [] }); ok("with no setting saved the phone's defaults are used");
const au = { on: false, data: true, at: "04:30", len: 90, exclude: ["com.a"] };
assert.deepEqual(overnightWith(au, "com.b", false), { on: false, data: true, at: "04:30", len: 90, exclude: ["com.a", "com.b"] }); ok("turning an app's overnight update off keeps every other value");
assert.deepEqual(overnightWith(au, "com.a", true), { on: false, data: true, at: "04:30", len: 90, exclude: [] }); ok("turning it back on removes the app from the exclude list");
assert.deepEqual(overnightWith(null, "com.z", false).exclude, ["com.z"]); ok("with no setting saved, only the app is excluded and the defaults are kept");
assert.equal(overnightHandles([{ pkg: "com.spotify.music" }], "com.spotify.music"), true); assert.equal(overnightHandles([], "com.a"), false); ok("the switch shows only for apps the overnight updater handles");

console.log(`apps-model: ${n} checks passed`);
