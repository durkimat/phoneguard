// The family page: what each phone's card says, where the pictures stand on the map, and what a picture may be.
import assert from "node:assert/strict";
import { cardFor, placePins, initials } from "../src/page/family-model.js";
import * as BD from "../src/hub/badge.js";
let n = 0; const ok = (m) => { n++; console.log("  ok  " + m); };
const T = Date.UTC(2026, 10, 30, 19, 0), MIN = 60_000;
const dev = (o = {}) => ({ did: "d1", name: "Sam", model: "J36", last_seen: T - 4 * MIN, state: { battery: 64 }, plugged: false, mode_name: "Day", override: "day", badge: { colour: BD.COLOURS[0] },
  location: { fix: [T - 4 * MIN, 51.75, -0.34, 8, "gps", "day"], tries: [], expected: true, every: 15 }, ...o });

let c = cardFor(dev(), T); assert.equal(c.short, "8 m · 4 min ago"); assert.equal(c.line, "Phone's estimate: about 8 m · GPS · taken 4 min ago"); assert.deepEqual(c.marker, { lat: 51.75, lon: -0.34, acc: 8, old: false, live: false, label: "Sam" }); assert.deepEqual([c.live, c.trail, c.follow.state], [false, [], "none"]);
assert.equal(c.battery, "Battery 64%"); assert.equal(c.mode, "Day (forced)"); assert.equal(c.checked, "Checked in 4 min ago"); assert.equal(c.low, false); ok("a phone with a good position");
c = cardFor(dev({ location: { fix: [T - 6 * MIN, 51.75, -0.34, 600, "network"], tries: [], expected: true, every: 15 }, state: { battery: 18 }, override: null }), T);
assert.equal(c.short, "About 600 m · 6 min ago"); assert.equal(c.low, true); assert.equal(c.mode, "Day"); assert.equal(cardFor(dev({ state: { battery: 10 }, plugged: true }), T).low, false); ok("approximate, and a low battery unless it is charging");
c = cardFor(dev({ location: { fix: [T - 120 * MIN, 51.75, -0.34, 25, "gps"], tries: [{ t: T - 3 * MIN, r: "old", why: "timeout", secs: 90, mode: "gps" }], expected: true, every: 15 } }), T);
assert.equal(c.short, "Old: 2 h ago"); assert.equal(c.level, "bad"); assert.deepEqual([c.marker.old, c.marker.label], [true, "Sam · 2 h ago"]); ok("an old position is greyed and says its age");
c = cardFor(dev({ location: { fix: null, tries: [{ t: T - 3 * MIN, r: "none", why: "off", mode: "gps" }], expected: true, every: 15 } }), T);
assert.equal(c.marker, null); assert.equal(c.short, "Location unavailable"); assert.match(c.line, /switched off/); ok("no position: nothing on the map, and the card says why");
c = cardFor(dev({ last_seen: T - 300 * MIN }), T); assert.equal(c.short, "Not checking in"); assert.equal(c.marker.old, true);
c = cardFor(dev({ location: { fix: [T - 50 * MIN, 51.75, -0.34, 10, "gps"], expected: false } }), T); assert.match(c.short, /^Location off · last 50 min ago$/); assert.equal(c.marker.old, true);
c = cardFor({ did: "d2", model: "J36", location: null, state: {}, badge: {} }, T); assert.equal(c.name, "J36"); assert.equal(c.battery, null); assert.equal(c.marker, null); assert.equal(c.checked, "Has not checked in"); ok("not checking in, location off, and a phone that has said nothing yet");
assert.deepEqual([initials("Sam"), initials("sam jones"), initials("Sam · tablet"), initials(""), initials("Élodie")], ["S", "SJ", "ST", "?", "É"]); ok("initials");

c = cardFor(dev({ follow: { state: "tracking", until: T + MIN, heard: T, trail: [[T - MIN, 51.74, -0.35], [T, 51.75, -0.34]] }, location: { fix: [T - 10_000, 51.75, -0.34, 9, "gps"], tries: [], expected: true, every: 0 } }), T);
assert.equal(c.live, true); assert.deepEqual(c.trail, [[51.74, -0.35], [51.75, -0.34]]); assert.equal(c.marker.live, true); assert.equal(c.marker.label, "Sam · just now"); ok("a tracked phone is marked live, with its trail and the age of its position");

// pictures: close phones must not hide each other, and each stays clear of every position's dot
const boxes = (points, at) => points.map((p, i) => { const half = Math.max(29, (p.label.length * 7.5 + 16) / 2), x = p.x + at[i][0], y = p.y + at[i][1]; return { l: x - half, r: x + half, t: y - 49, b: y + 28 }; });
const clash = (a, b) => a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b;
const check = (points, size) => { const at = placePins(points, size), bx = boxes(points, at); bx.forEach((a, i) => { bx.slice(i + 1).forEach((b) => assert.ok(!clash(a, b), "pictures overlap")); points.forEach((p) => assert.ok(!clash(a, { l: p.x - 6, r: p.x + 6, t: p.y - 6, b: p.y + 6 }), "a picture covers a dot")); }); return { at, bx }; };
assert.deepEqual(placePins([{ x: 400, y: 300, label: "Sam" }], { w: 800, h: 500 }), [[0, -64]]); ok("one picture stands straight above");
for (const count of [2, 3, 4, 6]) check(Array.from({ length: count }, (_, i) => ({ x: 400 + i, y: 300 + i, label: ["Sam", "Alex", "Robin · 2 h ago", "Kit", "Jo", "Sam · tablet"][i] })), { w: 900, h: 600 });
ok("up to six phones in the same spot: no picture hides another or any position");
const edge = check([{ x: 30, y: 30, label: "Sam" }, { x: 40, y: 35, label: "Alex" }], { w: 360, h: 300 }); assert.ok(edge.bx.every((b) => b.l >= 0 && b.t >= 0 && b.r <= 360 && b.b <= 300)); ok("near the map's edge the pictures stay on it");
assert.deepEqual(placePins([], { w: 1, h: 1 }), []);

// what a picture may be: a small bitmap, never SVG or a web address
const good = "data:image/jpeg;base64,/9j/4AAQSkZJRg==";
assert.equal(BD.clean({}, { pic: good }).pic, good); assert.equal(BD.clean({ pic: good }, { pic: null }).pic, undefined); assert.equal(BD.clean({ pic: good }, { colour: BD.COLOURS[2] }).pic, good);
for (const bad of ["https://example.com/a.jpg", "data:image/svg+xml;base64,PHN2Zz4=", "data:text/html;base64,PGI+", "data:image/png;base64,ab\"onerror=1", "data:image/jpeg;base64," + "A".repeat(90_000), 7]) assert.throws(() => BD.clean({}, { pic: bad }), /picture/);
assert.throws(() => BD.clean({}, { colour: "red;background:url(x)" }), /colour/); ok("only a small JPEG or PNG, and only the colours offered");
assert.equal(new Set([0, 1, 2, 3, 4, 5].map(BD.defaultColour)).size, 6); assert.equal(BD.defaultColour(6), BD.COLOURS[0]); ok("phones get different colours to begin with");
// every map must send OpenStreetMap the companion's address (it refuses maps without one), and nothing more
{ const fs = await import("node:fs"), { TILE_OPTIONS, TILE_URL } = await import("../src/page/map-tiles.js");
  assert.equal(TILE_OPTIONS.referrerPolicy, "origin"); assert.match(TILE_OPTIONS.attribution, /OpenStreetMap contributors/); assert.equal(TILE_URL, "https://tile.openstreetmap.org/{z}/{x}/{y}.png");
  let layers = 0; const dir = new URL("../src/page/", import.meta.url);
  for (const f of fs.readdirSync(dir).filter((x) => x.endsWith(".js"))) for (const m of fs.readFileSync(new URL(f, dir), "utf8").matchAll(/tileLayer\(([^)]*)\)/g)) { layers++; assert.equal(m[1], "TILE_URL, TILE_OPTIONS", f); }
  assert.equal(layers, 3); ok("every map layer uses the shared settings, which OpenStreetMap's rules need"); }
console.log(`\n${n} checks passed`);
