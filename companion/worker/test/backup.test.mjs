// Backups: which are kept (hub/backup.js), what is accepted, and the key locked with a recovery code (page/backup-model.js).
import assert from "node:assert/strict";
import { toDrop, cleanKey, cleanHead, cleanInfo } from "../src/hub/backup.js";
import { makeBackupKey, openBackupKey, holds } from "../src/page/backup-model.js";
import { buildConfig } from "../src/hub/schedule.js";
import * as H from "../src/hub/hub.js";
import * as S from "../src/hub/schedule.js";

let n = 0; const ok = (name) => { n++; console.log("  ok  " + name); };
const DAY = 86400_000, now = Date.parse("2026-12-13T12:00:00Z");

{
  const daily = Array.from({ length: 60 }, (_, i) => ({ id: "d" + i, t: now - i * DAY }));
  const kept = daily.filter((r) => !toDrop(daily, now).includes(r.id)).map((r) => r.id);
  assert.deepEqual(kept, ["d0", "d1", "d2", "d3", "d4", "d7", "d14", "d21", "d28"]); ok("five newest, then one a week for five weeks");
  assert.deepEqual(toDrop(daily.slice(0, 3), now), []); ok("a few are all kept");
}
{
  const { code, record } = await makeBackupKey();
  assert.match(code, /^([2-9A-Z]{4}-){4}[2-9A-Z]{4}$/); cleanKey(record); ok("a code and a record the companion accepts");
  assert.ok((await openBackupKey(record, code.toLowerCase().replace(/-/g, " "))).length > 100); ok("the code opens it however it is typed");
  await assert.rejects(openBackupKey(record, "AAAA-AAAA-AAAA-AAAA-AAAA"), /not right/); ok("a wrong code does not");
  assert.throws(() => cleanKey({ ...record, wrapped: "<script>" })); assert.throws(() => cleanHead({ epk: record.pub })); ok("rubbish is refused");
}
assert.deepEqual(cleanInfo({ contacts: 2, texts: -1, calls: "9", secret: "x" }), { contacts: 2 }); ok("only counts are kept");
assert.equal(holds({ contacts: 1, texts: 3 }), "1 contact, 3 texts"); assert.equal(holds({}), "settings only"); ok("counts in words");
{
  const ch = S.defaultChild("Phone");
  assert.equal(buildConfig(ch, now, { backup_pub: "AAAA" }).backup, undefined); ok("off until the parent turns it on");
  H.updateChild(ch, { backup: true }, now);
  assert.deepEqual(buildConfig(ch, now, { backup_pub: "AAAA" }).backup, { key: "AAAA" }); assert.equal(buildConfig(ch, now, {}).backup, undefined); ok("the phone gets the key when there is one");
  assert.throws(() => H.updateChild(ch, { backup: "yes" }, now)); ok("on or off only");
  assert.throws(() => H.setRestore(ch, { id: "b1", key: { alg: "none" } }, "n1")); ok("the restore key must be sealed");
}
console.log(`\n${n} checks passed`);
