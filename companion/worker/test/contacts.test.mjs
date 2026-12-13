import assert from "node:assert/strict";
import * as M from "../src/page/contacts-model.js";
import * as H from "../src/hub/hub.js";
import * as S from "../src/hub/schedule.js";
let n = 0; const ok = (c, m) => { assert.ok(c, m); n++; };
let next = 0; const id = () => "i" + ++next;

const ch = S.defaultChild("Phone");
H.setContacts(ch, [{ name: " Mum ", numbers: ["+44 7700-900 001"], emergency: true }, { name: "Dad", numbers: ["07700 900002", "", "07700 900002"], fixed: false }], id);
ok(ch.contacts.length === 2 && ch.contacts[0].name === "Mum" && ch.contacts[0].numbers[0] === "+447700900001" && ch.contacts[0].fixed === true && ch.contacts[0].emergency, "cleaned, fixed by default");
ok(ch.contacts[1].numbers.length === 1 && ch.contacts[1].fixed === false, "empty and repeated numbers dropped");
const first = ch.contacts[0].id;
H.setContacts(ch, [{ id: first, name: "Mummy", numbers: ["07700900001"] }, { id: "made-up", name: "X", numbers: ["999"] }, { id: first, name: "Y", numbers: ["111"] }], id);
ok(ch.contacts[0].id === first && ch.contacts[1].id !== "made-up" && ch.contacts[2].id !== first, "ids are ours: an unknown or repeated id is replaced");
assert.throws(() => H.setContacts(ch, [{ name: "", numbers: ["123"] }]), /needs a name/); n++;
assert.throws(() => H.setContacts(ch, [{ name: "A", numbers: ["x"] }]), /phone number/); n++;
assert.throws(() => H.setContacts(ch, "no"), /at most/); n++;
ok(S.buildConfig(ch, Date.UTC(2026, 11, 13), {}).contacts.length === 3, "in the phone's config");
H.setContacts(ch, []); ok(!("contacts" in S.buildConfig(ch, Date.UTC(2026, 11, 13), {})), "none: nothing in the config");

const vcf = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Gran Smith\r\nTEL;TYPE=CELL:+44 7700 900003\r\nTEL;TYPE=HOME:01727 000000\r\nEND:VCARD\r\nBEGIN:VCARD\nN:Jones;Sam;;;\nitem1.TEL:07700900004\nEND:VCARD\nBEGIN:VCARD\nFN:No Number\nEND:VCARD\nBEGIN:VCARD\nFN:Long\n Name\nTEL:tel:07700900005\nEND:VCARD\n";
const got = M.parseVcards(vcf);
ok(got.length === 3 && got[0].name === "Gran Smith" && got[0].numbers.length === 2 && got[1].name === "Sam Jones" && got[2].name === "LongName", "vCard names and numbers");
ok(got[2].numbers[0] === "07700900005", "tel: prefix removed");
ok(M.addedOnPhone([{ numbers: ["+447700900001"] }], [["Mum", "07700 900001"], ["Kit", "07700900009"]]).map((x) => x[0]).join() === "Kit", "the child's own additions");
console.log(`contacts: ${n} checks passed`);
