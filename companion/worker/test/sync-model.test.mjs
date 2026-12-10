import assert from "node:assert/strict";
import { syncSettings, syncMinutes, withSync, jobTime, syncSummary, LIVE, DAILY, BUTTON, OFF } from "../src/page/sync-model.js";
const ok = (t) => console.log("ok " + t);

assert.deepEqual(syncSettings({ location: "gps", loc_every: 5, wa: "30" }), { sync_every: 5, sync_loc: 1, sync_cal: 8, sync_mail: 8, sync_wa: 4 }); ok("older settings: 5 minute positions need a 5 minute cycle");
assert.deepEqual(syncSettings({ location: "off", loc_every: 30, wa: "open" }), { sync_every: 15, sync_loc: 2, sync_cal: 4, sync_mail: 4, sync_wa: BUTTON }); ok("older settings: defaults");
assert.equal(syncSettings({ wa: "off", loc_every: 0, location: "gps" }).sync_wa, OFF);
assert.equal(syncSettings({ loc_every: 0 }).sync_loc, LIVE);
assert.equal(syncSettings({ loc_every: 1440 }).sync_loc, DAILY); ok("off, live and daily carry over");
assert.deepEqual(syncMinutes({ sync_every: 30, sync_loc: BUTTON, sync_cal: 4, sync_mail: OFF, sync_wa: 1 }), { every: 30, loc: 1440, locManual: true, cal: 120, mail: -1, wa: 30 }); ok("turns become minutes");
const m = withSync({ location: "gps", loc_every: 30, wa: "30" }, "sync_every", 60);
assert.equal(m.sync_wa, 2); assert.equal(m.wa, "60"); assert.equal(m.loc_every, 120); ok("changing the cycle keeps the turns and updates the older fields");
assert.equal(jobTime({ sync_every: 15, sync_cal: 4 }, "sync_cal"), "Every hour");
assert.equal(jobTime({ sync_every: 15, sync_wa: BUTTON }, "sync_wa"), ""); ok("times under the pull-downs");
assert.equal(syncSummary({ sync_every: 15, sync_cal: 4, sync_mail: 4, sync_wa: 1 }), "Every 15 min · calendar and email every hour");
assert.equal(syncSummary({ sync_every: 60, sync_cal: 1, sync_mail: BUTTON, sync_wa: OFF }), "Every hour"); ok("summary");
