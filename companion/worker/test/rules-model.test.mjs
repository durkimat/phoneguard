// The Rules page's model (src/page/rules-model.js): week bars, colours, mode groups and their summaries, tamper summary, copying a day.
import assert from "node:assert/strict";
import { MODE_ROWS, MODE_GROUPS, groupSummary, optionText, weekRuns, weekRowText, clock, modeColours, tamperSummary, copyDay } from "../src/page/rules-model.js";

let n = 0; const ok = (name) => { n++; console.log("  ok  " + name); };
const names = { day: "Day", school: "School/work", night: "Night" };

// the bars: gaps are the base mode, runs are merged, the whole day is covered
{
  const runs = weekRuns([], "day");
  assert.deepEqual(runs, [{ from: 0, to: 1440, mode: "day", gap: true }]); ok("an empty day is one base-mode run");
  const r = weekRuns([[0, 420, "night"], [510, 930, "school"], [1260, 1440, "night"]], "day");
  assert.deepEqual(r.map((x) => [x.from, x.to, x.mode, x.gap]), [[0, 420, "night", false], [420, 510, "day", true], [510, 930, "school", false], [930, 1260, "day", true], [1260, 1440, "night", false]]);
  ok("gaps between blocks are the base mode, and midnight ends the last block");
  assert.equal(r.reduce((s, x) => s + (x.to - x.from), 0), 1440); ok("the runs cover exactly 24 hours");
}
// overlaps: the block that starts later wins where two overlap
{
  const r = weekRuns([[480, 600, "school"], [540, 660, "day"]], "night");
  assert.deepEqual(r.filter((x) => !x.gap).map((x) => [x.from, x.to, x.mode]), [[480, 540, "school"], [540, 660, "day"]]);
  ok("an overlap shows the later-starting block");
}
// midnight: an end of 1440 is midnight; an end before the start is not drawn; a start below zero is clamped
{
  assert.deepEqual(weekRuns([[1380, 1440, "night"]], "day").filter((x) => !x.gap), [{ from: 1380, to: 1440, mode: "night", gap: false }]);
  ok("an end of 1440 runs to midnight");
  assert.equal(weekRuns([[600, 540, "night"]], "day").filter((x) => !x.gap).length, 0); ok("a block that ends before it starts is not drawn");
  assert.deepEqual(weekRuns([[-30, 60, "night"]], "day")[0], { from: 0, to: 60, mode: "night", gap: false }); ok("a start before midnight is clamped to 0");
}
// text alternative
{
  assert.equal(weekRowText("Mon", [[0, 420, "night"], [420, 510, "school"]], "day", names), "Mon: Night 00:00 to 07:00, School/work 07:00 to 08:30, Day (base) 08:30 to 24:00");
  ok("the text alternative lists the times and marks the base mode");
  assert.equal(clock(1440), "24:00"); assert.equal(clock(65), "01:05"); ok("clock times");
}
// colours: first green, school/work amber, night violet, the rest distinct
{
  const c = modeColours(["day", "school", "night", "weekend", "holiday"]);
  assert.equal(c.day, "#5fae6e"); assert.equal(c.school, "#f0b050"); assert.equal(c.night, "#8b8fd8");
  assert.equal(new Set(Object.values(c)).size, 5); ok("stable colours: first green, school amber, night violet, the others distinct");
  assert.deepEqual(modeColours(["day", "school", "night"]), modeColours(["day", "school", "night"])); ok("colours do not change between calls");
}
// the mode settings: every key is in exactly one group
{
  const all = MODE_ROWS.map((r) => r[1]), grouped = MODE_GROUPS.flatMap((g) => g.keys);
  assert.equal(new Set(grouped).size, grouped.length, "no key twice");
  assert.deepEqual([...grouped].sort(), [...all].sort()); ok("every mode setting is in exactly one group");
  assert.deepEqual(MODE_GROUPS.map((g) => g.title), ["Screen and sound", "Calls and messages", "Apps", "Battery and radios", "Location", "Sync"]); ok("the six groups, in order");
}
// option labels and group summaries (the view's values)
{
  assert.equal(optionText("sound", "silent"), "Silent"); assert.equal(optionText("sound", "x"), "x"); ok("option labels");
  const mode = { gray: true, sound: "silent", launcher: "nokia", touch: false, shade: true, allow: ["a", "b", "c", "d", "e"], kiosk: true, camera: false, inbound: false, wa: "30", notes: "off", radios_sleep: true, radios_after_sec: 60, screen_off_min: 5, location: "gps", loc_every: 15 };
  assert.equal(groupSummary("screen", mode), "Grey screen · Silent sound · Nokia screens · no touch"); ok("screen summary");
  assert.equal(groupSummary("calls", mode), "Incoming calls hang up · notifications cleared"); ok("calls summary");
  assert.equal(groupSummary("apps", mode), "5 apps allowed · locked to allowed apps · no camera"); ok("apps summary counts the apps");
  assert.equal(groupSummary("apps", { allow: ["a"], camera: true }), "1 app allowed · not locked to apps"); ok("apps summary, singular");
  assert.equal(groupSummary("battery", mode), "Radios sleep when locked · radios off after 1 min · apps closed 5 min after the screen goes off"); ok("battery summary");
  assert.equal(groupSummary("location", mode), "GPS (best available)"); ok("location summary");
  assert.equal(groupSummary("location", { location: "off", loc_every: 30 }), "Location off"); ok("location off");
  assert.equal(groupSummary("location", { location: "network", loc_every: 0 }), "Low accuracy (no GPS)"); ok("location accuracy");
  assert.equal(groupSummary("sync", { sync_every: 15, sync_cal: 4, sync_mail: 4, sync_wa: 1 }), "Every 15 min · calendar and email every hour"); ok("sync summary");
  assert.equal(groupSummary("screen", {}), "Colour screen · Normal sound · Normal home screen"); ok("missing values take the defaults");
}
// tamper protection summary
{
  const rec = ["no_factory_reset", "no_safe_boot", "no_config_date_time"];
  assert.deepEqual(tamperSummary(null, rec), { changed: 0, text: "Recommended settings" }); ok("no stored list is the recommended set");
  assert.equal(tamperSummary([...rec].sort(), rec).text, "Recommended settings"); ok("a stored list equal to the recommended set says so");
  assert.equal(tamperSummary(["no_factory_reset", "no_vpn"], rec).text, "3 changed from recommended"); ok("differences are counted both ways");
  assert.equal(tamperSummary(["no_factory_reset"], rec).changed, 2); ok("one removed counts once");
}
// copying a day: only the chosen days change, the source and the others are kept, and nothing is shared
{
  const week = { 1: [[0, 60, "night"]], 2: [[0, 30, "day"]], 3: [[100, 200, "school"]], 4: [], 5: [], 6: [], 7: [[300, 400, "day"]] };
  const copied = copyDay(week, "1", ["3", "5"]);
  assert.deepEqual(copied["3"], [[0, 60, "night"]]); assert.deepEqual(copied["5"], [[0, 60, "night"]]);
  assert.deepEqual(copied["2"], [[0, 30, "day"]]); assert.deepEqual(copied["7"], [[300, 400, "day"]]); assert.deepEqual(copied["1"], [[0, 60, "night"]]);
  copied["3"][0][1] = 999; assert.equal(copied["1"][0][1], 60); ok("copy replaces the chosen days only, and copies do not share arrays");
  assert.equal(copyDay(week, "1", ["1"])["1"][0][1], 60); ok("copying a day onto itself changes nothing");
}

console.log(`rules-model: ${n} checks passed`);
