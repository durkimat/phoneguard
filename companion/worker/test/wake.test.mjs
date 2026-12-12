import assert from "node:assert/strict";
import * as W from "../src/hub/wake.js";
import * as C from "../src/hub/cosmic.js";
let n = 0; const ok = (c, m) => { assert.ok(c, m); n++; };
const KEY = "00".repeat(32), min = 60_000;

// test vectors shared with the phone (controller WakeCodeTest)
const vec = [1, 2, 3, 20].map((c) => W.digits(KEY, c));
const got = await Promise.all(vec);
console.log("vectors", got.join(" "));
ok(got.every((d) => /^\d{8}$/.test(d)) && new Set(got).size === 4, "digits differ and have 8 digits");
ok((await W.messageFor(KEY, 1)) === "pg-wake " + got[0], "message");
ok((await W.match(KEY, 0, "pg-wake " + got[0])) === 1, "match in window");
ok((await W.match(KEY, 0, "pg-wake " + got[3])) === 20, "end of window");
ok((await W.match(KEY, 1, "pg-wake " + got[0])) === 0, "used code");
ok((await W.match(KEY, 0, "pg-wake " + got[0] + " ")) === 0 && (await W.match(KEY, 0, "hi pg-wake " + got[0])) === 0, "whole message only");
ok((await W.match("11".repeat(32), 0, "pg-wake " + got[0])) === 0, "other key");

const base = { on: true, number: "447700900701", lastSeen: 0, cycleMin: 15, grid: true, sent: [] };
const at = (h, m) => Date.UTC(2026, 11, 11, h, m, 0);
ok(!W.decide({ ...base, on: false, now: at(10, 1), lastSeen: at(10, 0) - 20 * min }).send, "off");
ok(!W.decide({ ...base, number: "", now: at(10, 1), lastSeen: at(9, 0) }).send, "no number");
ok(!W.decide({ ...base, now: at(10, 1), lastSeen: at(10, 0) }).send, "in use");
ok(W.decide({ ...base, now: at(10, 1), lastSeen: at(9, 50) }).send, "next slot 10:15 is 14 minutes away");
ok(!W.decide({ ...base, now: at(10, 14), lastSeen: at(9, 50) }).send && W.decide({ ...base, now: at(10, 14), lastSeen: at(9, 50) }).why === "checks in soon", "slot a minute away");
ok(W.decide({ ...base, now: at(10, 12), lastSeen: at(9, 50) }).send === true, "3 minutes away sends");
ok(!W.decide({ ...base, now: at(10, 13), lastSeen: at(9, 50) }).send, "exactly 2 minutes away does not");
ok(W.decide({ ...base, grid: false, now: at(10, 4), lastSeen: at(9, 50) }).send === false, "old app: due in a minute");
ok(W.decide({ ...base, grid: false, now: at(10, 30), lastSeen: at(9, 50) }).send === true, "old app: overdue, so text");
ok(W.decide({ ...base, grid: false, now: at(10, 1), lastSeen: at(9, 50) }).send === true, "old app: 4 minutes away");
ok(W.decide({ ...base, now: at(10, 1), lastSeen: at(9, 50), cycleMin: 240 }).send, "4 hour cycle");
const recent = [at(10, 0) - 5 * min, at(10, 0) - 10 * min, at(10, 0) - 20 * min];
ok(W.decide({ ...base, now: at(10, 1), lastSeen: at(9, 50), sent: recent }).why === "limit", "rate limit");
ok(W.decide({ ...base, now: at(10, 1), lastSeen: at(9, 50), sent: [at(8, 0), at(8, 5), at(8, 10)] }).send, "old texts do not count");
ok(W.decide({ ...base, now: at(10, 1), lastSeen: null }).send, "never seen");

ok(C.normalizeNumber("07700 900701") === "447700900701" && C.normalizeNumber("+44 7700 900701") === "447700900701" && C.normalizeNumber("0044 7700 900701") === "447700900701", "UK numbers");
ok(C.normalizeNumber("abc") === "" && C.normalizeNumber("") === "", "bad numbers");
ok(C.sendBody("Phone & Co", "a<b", "447700900701").includes("<sender>Phone &amp; Co</sender><message>a&lt;b</message>"), "escaped");
ok(C.parseReply(200, "<sendsms><batch>77</batch><mobilestatus><mobile>1</mobile><statusid>SUCCESS</statusid><statustext>Success</statustext></mobilestatus></sendsms>").ok, "success");
ok(!C.parseReply(402, "").ok && /credit/.test(C.parseReply(402, "").detail), "no credit");
ok(/INSUFFICIENT_CREDIT/.test(C.parseReply(200, "<statusid>INSUFFICIENT_CREDIT</statusid><statustext>none</statustext>").detail), "status id shown");
let seen; const r = await C.send({ user: "u", pass: "p", sender: "PG" }, "447700900701", "pg-wake 12345678", async (u, o) => { seen = { u, o }; return { status: 200, text: async () => "<sendsms><batch>1</batch><statusid>SUCCESS</statusid></sendsms>" }; });
ok(r.ok && seen.o.headers.authorization === "Basic " + btoa("u:p") && seen.u.endsWith("/sms/send"), "send");
ok(!(await C.send({ user: "u", pass: "p" }, "1", "x", async () => { throw new Error("down"); })).ok, "network failure is a result, not a throw");
console.log(`wake: ${n} checks passed`);

// the parent's switches and what the phone is given
import * as H from "../src/hub/hub.js";
import * as S from "../src/hub/schedule.js";
const ch = S.defaultChild("Phone");
assert.throws(() => H.setWake(ch, { on: true }), /number first/); n++;
assert.throws(() => H.setWake(ch, { number: "nonsense" }), /does not look/); n++;
H.setWake(ch, { number: "07700 900701", on: true });
ok(ch.wake.on && ch.wake.number === "447700900701" && /^[0-9a-f]{64}$/.test(ch.wake.key) && ch.wake.ctr === 0, "turned on with a key and a counter");
const key = ch.wake.key; H.setWake(ch, { on: false }); H.setWake(ch, { on: true });
ok(ch.wake.key === key, "switching off and on keeps the key");
const cfg = S.buildConfig(ch, Date.UTC(2026, 11, 11, 10), {});
ok(cfg.wake?.key === key, "the phone's config carries the key");
H.setWake(ch, { on: false });
ok(S.buildConfig(ch, Date.UTC(2026, 11, 11, 10), {}).wake?.key === key, "off for automatic texts: the phone still holds its key, for texts from a parent's phone");
{ const fresh = S.defaultChild("Phone"), rt = H.newRuntime(); H.mergeSync(fresh, rt, { state: { wake: true }, apps: [] }, 1);
  ok(/^[0-9a-f]{64}$/.test(fresh.wake?.key), "a phone that can be woken gets its key at its first check-in");
  const k = fresh.wake.key; H.mergeSync(fresh, rt, { state: { wake: true }, apps: [] }, 2); ok(fresh.wake.key === k, "and keeps it");
  const old = S.defaultChild("Phone"); H.mergeSync(old, H.newRuntime(), { state: {}, apps: [] }, 1); ok(!old.wake, "an older app gets none"); }
console.log(`wake: ${n} checks passed in total`);

// the parent's own phone sends the text
{
  const c = S.defaultChild("Phone"); await assert.rejects(H.wakeCodeForParent(c, 0), /number first/); n++;
  H.setWake(c, { number: "07700 900701", on: true }); H.setWake(c, { on: false });
  const a = await H.wakeCodeForParent(c, 1000), b = await H.wakeCodeForParent(c, 2000), d = await H.wakeCodeForParent(c, 400_000);
  ok(a.number === "447700900701" && /^pg-wake \d{8}$/.test(a.text), "number and text");
  ok(a.text === b.text, "pressed twice: the same code");
  ok(d.text !== a.text && c.wake.ctr === 2, "after five minutes a new one");
  ok((await W.match(c.wake.key, 0, d.text)) === 2 && (await W.match(c.wake.key, 0, a.text)) === 1, "both check out on the phone's side");
}
console.log(`wake: ${n} checks passed with the parent's text`);
{
  const c = S.defaultChild("Phone"), rt = H.newRuntime();
  H.mergeSync(c, rt, { state: { wake: true, number: "+447700900701" }, apps: [] }, 1);
  ok(c.wake.number === "447700900701" && c.wake.from === "phone", "the phone's own number is taken from what it reports");
  H.mergeSync(c, rt, { state: { wake: true, number: "07700900999" }, apps: [] }, 2); ok(c.wake.number === "447700900999", "a new SIM changes a number the phone reported");
  H.setWake(c, { number: "07700 900123" }); ok(c.wake.from === "parent", "typed by a parent");
  H.mergeSync(c, rt, { state: { wake: true, number: "07700900555" }, apps: [] }, 3); ok(c.wake.number === "447700900123", "a number a parent typed is never overwritten");
  const d = S.defaultChild("Phone"); H.mergeSync(d, H.newRuntime(), { state: { number: "abc" }, apps: [] }, 1); ok(!d.wake?.number, "rubbish is ignored");
}
console.log("wake: own number checks done");
