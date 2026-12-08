// The one-line summaries on a phone's home screen (src/page/phone-model.js).
import assert from "node:assert/strict";
import { rulesLine, appsLine, servicesLine, softwareLine, phoneLine, todoArea, phoneStatus } from "../src/page/phone-model.js";

let n = 0; const ok = (name) => { n++; console.log("  ok  " + name); };
assert.equal(rulesLine({}, "Day"), "No timetable yet"); ok("no timetable says so");
assert.equal(rulesLine({ 1: [[0, 60, "day"]], 2: [], 3: [[0, 60, "day"]] }, "Day"), "2 days set · base Day"); ok("days with blocks are counted");
assert.equal(rulesLine({ 1: [[0, 60, "day"]] }), "1 day set"); ok("one day is singular");
assert.equal(appsLine(14, 0), "14 apps"); assert.equal(appsLine(1, 1), "1 app · 1 new one waiting for you"); assert.equal(appsLine(5, 2), "5 apps · 2 new ones waiting for you"); ok("apps line counts the new ones");
assert.equal(servicesLine({ whatsappLinked: true, email: false, calendars: 1 }), "WhatsApp linked · no email · 1 calendar"); ok("services line");
assert.equal(softwareLine([]), "Not reported yet"); ok("software not reported");
assert.equal(softwareLine([{ state: "current" }]), "Up to date"); ok("software up to date");
assert.equal(softwareLine([{ state: "available" }, { state: "available" }]), "2 updates available"); ok("available updates are counted");
assert.equal(softwareLine([{ state: "available", job: "j" }, { state: "installing" }]), "1 under way"); ok("a queued or running update is under way, not available");
assert.equal(softwareLine([{ state: "failed" }, { state: "available" }]), "1 failed"); ok("a failure is shown before updates");
assert.equal(phoneLine({ lockSet: true, timeLocal: true }), "Screen lock set · time can be set on the phone"); ok("phone line");
assert.equal(todoArea("timetable"), "rules"); assert.equal(todoArea("services"), "services"); ok("still-to-set-up items go to Rules or Services");

assert.deepEqual(phoneStatus({}), { charging: null, plug: null, net: null, alarm: null, ringer: null }); ok("an older phone's status is all unknown");
assert.deepEqual(phoneStatus({ charging: true, plug: "usb", net: "wifi", alarm: 1700000000000, ringer: "silent" }), { charging: true, plug: "usb", net: "wifi", alarm: 1700000000000, ringer: "silent" }); ok("the phone's values are kept");
assert.deepEqual(phoneStatus({ charging: "yes", plug: "laser", net: "satellite", alarm: 0, ringer: "loud" }), { charging: null, plug: null, net: null, alarm: null, ringer: null }); ok("values that are not the phone's are dropped");
assert.equal(phoneStatus({ plug: "" }).plug, ""); assert.equal(phoneStatus({ alarm: -5 }).alarm, null); assert.equal(phoneStatus(null).net, null); ok("an empty plug is kept as empty; a zero or negative alarm is none");
console.log(`phone-model: ${n} checks passed`);
