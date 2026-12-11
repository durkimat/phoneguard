// Parent page: three sections (Family, Devices, Settings) under one bar. Family: one map, a tile per phone, and what needs a decision.
// Devices: a phone chosen from the chips, its screen below (its areas and their pages are in the URL). Settings: sign-in, the switches that apply to all phones, and the companion's version.
// All text from the server is set with textContent (phone names are untrusted).
import { qrSvg } from "/qr.js";
import { enrolPayload } from "/enrol.js";
import { exchangeCode, storeRefreshToken } from "/spotify.js";
import { h, ago, cmpVer, section, locationWarning, status, check, select, field, companionLine } from "/ui.js";
import { supported, signInWithPasskey, addPasskey, addWithInvite } from "/passkey.js";
import { phoneScreen } from "/phone.js";
import { familyView } from "/family.js";
import { trackScreen } from "/track-view.js";
import { needsYou } from "/needs-model.js";
import { face } from "/face.js";
import { initials } from "/family-model.js";

const $app = document.getElementById("app");
const SECTIONS = [["family", "Family", "⌂"], ["devices", "Devices", "▯"], ["settings", "Settings", "⚙"]];
// #devices/<did>/<area>: the area is a home-screen area (rules, apps, ...) or a page inside one (apps/add, apps/<package>)
const HASH = /#(family|devices|settings)(?:\/([a-z0-9]+)(?:\/([A-Za-z0-9_./-]+))?)?$/;

let key = null, deepSpotify = null, welcome = false, invite = null, section_ = "family", devDid = null, devArea = "";
let onHome = false;   // the family section is showing: the poll below brings it up to date
try {
  const hsh = location.hash, m = /[#&]k=([\w-]+)/.exec(hsh); deepSpotify = /[#&]spotify=(\w+)/.exec(hsh)?.[1] ?? null;
  if (/[#&]welcome=1/.test(hsh)) { welcome = true; localStorage.removeItem("pgWelcomeDone"); }
  const at = HASH.exec(hsh); if (at) { section_ = at[1]; devDid = at[2] ?? null; devArea = at[3] ?? ""; }
  if (m) { localStorage.setItem("pgKey", m[1]); history.replaceState(null, "", location.pathname); }
  const iv = /[#&]add=([\w-]+)/.exec(hsh); if (iv) { invite = iv[1]; history.replaceState(null, "", location.pathname); }
  key = localStorage.getItem("pgKey");
} catch { /* private mode */ }

async function api(path, method = "GET", body) {
  const r = await fetch("/api" + path, { method, headers: { authorization: "Bearer " + key, "content-type": "application/json" }, body: body ? JSON.stringify(body) : undefined });
  const j = await r.json().catch(() => ({}));
  if (r.status === 401) { try { localStorage.removeItem("pgKey"); } catch {} key = null; render(); throw new Error("Please sign in again"); }
  if (!r.ok) { const e = new Error(j.error ?? "Something went wrong"); e.problems = j.problems; throw e; }
  return j;
}

// Going to a section, a phone or one of its pages is a history step, so browser back returns to the page before. A redraw that finishes late does nothing.
// [area] is "" for the phone's home screen; the URL records it, so reload and back work.
function go(sec, did, area = "") {
  const before = section_, beforeArea = devArea; section_ = sec; if (did !== undefined) devDid = did;
  devArea = sec === "devices" ? area : "";
  const hash = "#" + sec + (sec === "devices" && devDid ? "/" + devDid + (devArea ? "/" + devArea : "") : "");
  if (location.hash !== hash) { try { history.pushState({ pg: 1, sec, did: devDid, area: devArea }, "", location.pathname + hash); } catch { /* private mode */ } }
  if (sec !== before || devArea !== beforeArea) window.scrollTo(0, 0);
  render();
}
addEventListener("popstate", (e) => {
  const at = HASH.exec(location.hash); if (!e.state?.pg && location.hash && !at) return;   // another hash (an add-a-device link) is handled by hashchange; the first page is Family
  if (e.state?.pg) { section_ = e.state.sec; devDid = e.state.did ?? null; devArea = e.state.area ?? ""; } else { section_ = at?.[1] ?? "family"; devDid = at?.[2] ?? null; devArea = at?.[3] ?? ""; }
  render();
});

// The family section while it is showing: brought up to date in place, so the map stays as the parent left it.
let family = null, familyWaiting = "", needsEl = null, homeLooked = 0, lookedAt = 0, seq = 0;
const alertsFor = (list) => Object.fromEntries(list.filter((d) => d.location_alert).map((d) => [d.did, "Location is not arriving. " + locationWarning(d.location_alert, d.state?.version)]));
const waitingKey = (list) => list.map((p) => p.id).join(",");
const newerCompanion = (fam) => { const c = fam?.latest?.companion, mine = fam?.companion?.version; return c?.version && mine && cmpVer(c.version, mine) > 0 ? { version: c.version, mine, url: String(fam.latest.html_url ?? "") } : null; };
const viewsOf = async (phones) => Object.fromEntries(await Promise.all(phones.map(async (d) => [d.did, await api(`/devices/${d.did}/view`).catch(() => null)])));

async function render() {
  const my = ++seq; onHome = section_ === "family"; family = null; needsEl = null;
  $app.replaceChildren();
  if (invite) return $app.append(addDeviceView());
  if (!key) return $app.append(signIn());
  try {
    const [waiting, listed, fam] = await Promise.all([api("/pairings"), api("/devices"), api("/options")]);
    const phones = [...listed].sort((a, b) => String(a.name).localeCompare(String(b.name)) || String(a.did).localeCompare(String(b.did)));
    if (my !== seq) return;
    if (deepSpotify) { const d = phones.find((x) => x.did === deepSpotify); deepSpotify = null; if (d) { section_ = "devices"; devDid = d.did; devArea = "services/music"; } }   // the sign-in came back: the Music page shows the connection
    onHome = section_ === "family"; familyWaiting = waitingKey(waiting);
    const views = onHome ? await viewsOf(phones) : {};
    if (my !== seq) return;
    const body = section_ === "devices" ? devicesPage(phones, fam) : section_ === "settings" ? settingsPage(fam) : familyPage(phones, waiting, fam, views);
    $app.replaceChildren(navBar(), ...body);
    if (onHome) lookAtCompanion(fam);
  } catch (e) { $app.append(h("p", { class: "bad" }, e.message)); }
}

function navBar() {
  return h("nav", { class: "tabbar", "aria-label": "Sections" }, SECTIONS.map(([id, label, icon]) => h("button", { class: `navb${section_ === id ? " on" : ""}`, "aria-current": section_ === id ? "page" : null, on: { click: () => go(id) } },
    h("span", { class: "ico", "aria-hidden": "true" }, icon), h("span", {}, label))));
}

function familyPage(phones, waiting, fam, views) {
  const parts = [welcomeCard()];
  if (phones.length) { family = familyView({ open: (did) => go("devices", did), api, changed: () => refreshHome() }); parts.push(family.el); family.update(phones, alertsFor(phones)); }
  else parts.push(h("p", { class: "mut" }, "No phones yet. Use Devices to add one."));
  needsEl = h("div", {}, needsItems(needsYou({ pairings: waiting, phones, views, companion: newerCompanion(fam) })));
  parts.push(needsEl);
  return parts;
}

async function refreshHome() {
  if (!family?.el.isConnected) return render();
  homeLooked = Date.now();
  try {
    const [waiting, listed, fam] = await Promise.all([api("/pairings"), api("/devices"), api("/options")]);
    const phones = [...listed].sort((a, b) => String(a.name).localeCompare(String(b.name)) || String(a.did).localeCompare(String(b.did)));
    if (!onHome || !family?.el.isConnected) return;
    if (waitingKey(waiting) !== familyWaiting || !phones.length) return render();
    family.update(phones, alertsFor(phones));
    // the list is not redrawn while the parent is typing in it (a pairing code)
    if (needsEl && !needsEl.contains(document.activeElement)) needsEl.replaceChildren(...needsItems(needsYou({ pairings: waiting, phones, views: await viewsOf(phones), companion: newerCompanion(fam) })));
  } catch { /* the next look may work */ }
}

// The newest companion release is asked for when the family page is opened and the last look is over 10 minutes old.
function lookAtCompanion(fam) {
  if (fam.latest?.checked && Date.now() - fam.latest.checked <= 10 * 60_000) return;
  if (Date.now() - lookedAt < 10 * 60_000) return;
  lookedAt = Date.now(); api("/check-updates", "POST", {}).then(() => { if (onHome) refreshHome(); }).catch(() => {});
}

// "Needs you": the items the Family page lists (empty means the list is hidden).
function needsItems(items) {
  if (!items.length) return [];
  return [h("h2", {}, "Needs you"), ...items.map((it) => it.kind === "pairing" ? pairingCard(it) : it.kind === "companion" ? companionCard(it) : needRow(it))];
}
function needRow(it) {
  const go_ = () => go("devices", it.did, it.area);
  const [title, sub] = it.kind === "apps" ? [`${it.name}: ${it.labels.length === 1 ? "new app" : `${it.labels.length} new apps`} waiting`, `${it.labels.join(", ")}. Decide whether it may run.`]
    : [`${it.name}: software updates available`, `${it.names.join(", ")}. Update them from Core software.`];
  return h("div", { class: "card needrow", role: "button", tabindex: "0", on: { click: go_, keydown: (e) => { if (e.key === "Enter") go_(); } } },
    h("div", { class: "pbody" }, h("strong", {}, title), h("div", { class: "mut" }, sub)), h("span", { class: "chev", "aria-hidden": "true" }, "›"));
}
function companionCard(it) {
  const more = it.url.startsWith("https://github.com/") ? h("a", { href: it.url, target: "_blank", rel: "noopener" }, "What is new") : null;
  return h("div", { class: "card" }, h("strong", {}, `A newer companion is available: ${it.version} (this one is ${it.mine})`), h("p", { class: "mut" }, "Nothing is lost when you update. On the computer you set this up with, run the setup tool and choose ", h("strong", {}, "Update my companion"), ". It takes about a minute. ", more));
}

// Shown once after the wizard: the move from setting up to looking after the phone.
function welcomeCard() {
  let done = false; try { done = localStorage.getItem("pgWelcomeDone") === "1"; } catch { /* private mode */ }
  if (!welcome || done) return h("div", {});
  const box = h("div", { class: "card welcome" }, h("strong", {}, "Setup finished"), h("p", {}, "Your family's companion is set up and the phone is connected. From now on this is your control page."),
    h("p", { class: "mut" }, "This is your family page: each phone on a map, with how it is doing beside it. Open a phone to see more and change its settings; anything you skipped in the wizard is there under Still to set up. Bookmark this page, and keep the link private."),
    h("button", { class: "pri", on: { click: () => { welcome = false; try { localStorage.setItem("pgWelcomeDone", "1"); } catch { /* private mode */ } box.remove(); } } }, "Got it"));
  return box;
}

function signIn() {
  const i = h("input", { type: "password", placeholder: "Parent key", "aria-label": "Parent key", autocomplete: "off" }), msg = h("p", { class: "bad" });
  const save = (k) => { key = k; try { localStorage.setItem("pgKey", key); } catch { /* private mode */ } render(); };
  const pass = supported() ? h("div", {}, h("p", {}, "Use this device's fingerprint, face or screen PIN."), h("div", { class: "row" }, h("button", { class: "pri", on: { click: async () => { msg.textContent = ""; try { save(await signInWithPasskey()); } catch (e) { msg.textContent = e.message; } } } }, "Sign in with a passkey")), h("p", { class: "mut" }, "No passkey on this device yet? Use your parent key below, then add one from the page.")) : null;
  return h("div", { class: "card" }, pass, h("p", {}, "Open the private link the setup tool gave you, or paste your parent key here."), h("div", { class: "row" }, i, h("button", { class: pass ? "" : "pri", on: { click: () => save(i.value.trim()) } }, "Sign in")), msg);
}

// Opened from another signed-in browser's "Add another device" link (one use, 10 minutes).
function addDeviceView() {
  const msg = h("p", { class: "bad" });
  if (!supported()) return h("div", { class: "card" }, h("strong", {}, "Add this device"), h("p", {}, "This browser cannot make passkeys. Try the device's main browser, or sign in with your parent key."));
  return h("div", { class: "card" }, h("strong", {}, "Add this device"), h("p", {}, "You were sent here from a device that is already signed in. Press the button and use this device's fingerprint, face or screen PIN. After that you can sign in here without the long parent key."),
    h("div", { class: "row" }, h("button", { class: "pri", on: { click: async () => { msg.textContent = ""; try { key = await addWithInvite(invite); try { localStorage.setItem("pgKey", key); } catch { /* private mode */ } invite = null; render(); } catch (e) { msg.textContent = e.message; } } } }, "Add this device")), msg);
}

// Offered once on a browser that signed in with the long key and has no passkey yet (shown under Settings).

async function signOut() {
  if (key?.startsWith("s.")) { try { await api("/session/signout", "POST", {}); } catch { /* already signed out */ } }
  try { localStorage.removeItem("pgKey"); } catch { /* private mode */ } key = null; render();
}

// Passkeys, other signed-in browsers and the add-a-device link (the Signing in part of Settings).
function accountSection(title, open) {
  const body = h("div", {}, h("p", { class: "mut" }, "Loading...")), sec = section(title, open, body), msg = h("p", { class: "bad" });
  const when = (t) => (t ? ago(t) : "never"), fail = (e) => { msg.textContent = e.message; };
  async function draw(invited) {
    const d = await api("/passkeys");
    const invite_ = invited ? h("div", { class: "card" }, h("strong", {}, "Add another device"), h("p", { class: "mut" }, "On the other device open this link (or scan the code). It works once, for 10 minutes."), h("div", { class: "qr", html: qrSvg(invited) }), h("input", { readonly: true, value: invited, "aria-label": "One-time link", on: { click: (e) => e.target.select() } })) : null;
    body.replaceChildren(...[h("p", { class: "mut" }, "A passkey is a device's fingerprint, face or screen PIN. Your parent key keeps working too, so you cannot lock yourself out."),
      d.passkeys.length ? h("div", {}, d.passkeys.map((p) => h("div", { class: "row" }, h("span", {}, `${p.name}: added ${when(p.created)}, last used ${when(p.last_used)}`), h("button", { on: { click: async () => { if (!confirm(`Remove the passkey for ${p.name}?`)) return; try { await api("/passkey/remove", "POST", { id: p.id }); draw(); } catch (e) { fail(e); } } } }, "Remove")))) : h("p", { class: "mut" }, "No passkeys yet."),
      h("div", { class: "row" }, supported() ? h("button", { class: "pri", on: { click: async () => { msg.textContent = ""; try { await addPasskey(api); draw(); } catch (e) { fail(e); } } } }, "Add a passkey on this device") : null,
        h("button", { on: { click: async () => { msg.textContent = ""; try { const r = await api("/passkey/invite", "POST", {}); draw(`${location.origin}/#add=${r.token}`); } catch (e) { fail(e); } } } }, "Add another device")), invite_,
      h("p", { class: "mut" }, `Signed-in browsers: ${d.sessions.length}${d.sessions.length ? " (" + d.sessions.map((x) => `${x.name}${x.current ? ", this one" : ""}`).join("; ") + ")" : ""}.`),
      h("div", { class: "row" }, h("button", { on: { click: () => { if (confirm("Sign out of this browser? You will need a passkey or your parent link to get back in.")) signOut(); } } }, "Sign out of this browser"),
        h("button", { on: { click: async () => { if (!confirm("Sign out of every browser that used a passkey? Your parent key and the link still work.")) return; try { await api("/session/signout-all", "POST", {}); draw(); } catch (e) { fail(e); } } } }, "Sign out everywhere")), msg].filter(Boolean));
  }
  sec.addEventListener("toggle", () => { if (sec.open) draw().catch(fail); });
  if (open) draw().catch(fail);
  return sec;
}

// The Devices section: a chip per phone (and Add), then the chosen phone's screen.
function devicesPage(phones, fam) {
  const addSlot = h("div", { id: "add" }), add = () => addPhone(addSlot).catch((e) => alert(e.message));
  if (phones.length && !phones.some((p) => p.did === devDid)) { devDid = phones[0].did; devArea = ""; }
  const chips = h("div", { class: "chips", role: "group", "aria-label": "Phones" }, phones.map((p) => h("button", { class: `chip${p.did === devDid ? " on" : ""}`, "aria-pressed": String(p.did === devDid), on: { click: () => go("devices", p.did) } }, face({ ...p.badge, initials: initials(p.name || p.model) }, 22), p.name || p.model || "Phone")),
    h("button", { class: "chip", on: { click: add } }, "+ Add"));
  const out = [chips, addSlot];
  if (!phones.length) out.push(h("div", { class: "card" }, h("strong", {}, "No phones yet"), h("p", { class: "mut" }, "On the child's phone open Phone Guard and scan the code shown here, or type the address and code. The phone then waits under Needs you on the Family page to be approved."),
    h("div", { class: "row" }, h("button", { class: "pri", on: { click: add } }, "Add a phone"), h("a", { href: "/guide" }, "How this works and how to set things up"))));
  else {
    const screen = h("div", { class: "phonescreen" });
    out.push(screen);
    phoneScreen({ api, app: screen, go, track: (id, name, tz, slot) => trackScreen({ api, app: slot, back: () => go("devices", id) }, id, name, tz) }, devDid, devArea)
      .catch((e) => screen.replaceChildren(h("p", { class: "bad" }, e.message)));
  }
  return out;
}

// The text service (Cosmic SMS) that wakes a phone by text. The password is kept by the companion and never shown again.
function smsCard(fam) {
  const st = status(), sms = fam.sms ?? { set: false }, user = h("input", { value: sms.user ?? "", placeholder: "Account username", autocomplete: "off", "aria-label": "Cosmic SMS username" }),
    pass = h("input", { type: "password", placeholder: sms.set ? "API password set (type a new one to replace it)" : "API password", autocomplete: "off", "aria-label": "Cosmic SMS API password" }),
    sender = h("input", { value: sms.sender ?? "PhoneGuard", maxlength: "11", autocomplete: "off", "aria-label": "Sender name" });
  const call = (body, ok) => { st("mut", "Saving..."); return api("/sms", "POST", body).then(() => { st("ok", ok); render(); }, (e) => st("bad", e.message)); };
  return h("div", { class: "card" },
    h("p", { class: "mut" }, "Lets a phone be woken by a text when something is waiting for it and it will not check in for a while (Track now, Ring, Message). Sign up at cosmicsms.com, add a little credit, and copy the username and API password from its Settings. A text costs a few pence."),
    h("p", { class: sms.set ? "ok" : "mut" }, sms.set ? `Set up for ${sms.user}.` : "Not set up yet."),
    field("Username", user), field("API password", pass), field("Sender name", sender, "Shown as who the text is from: letters and digits, up to 11."),
    h("div", { class: "row" }, h("button", { class: "pri", on: { click: () => call({ user: user.value, pass: pass.value, sender: sender.value }, "Saved.") } }, "Save"),
      sms.set ? h("button", { on: { click: () => confirm("Remove the text service? Phones will no longer be woken by text.") && call({ clear: true }, "Removed.") } }, "Remove") : null), st.el);
}

// The Settings section: the switches that apply to every phone, the sign-in, and the companion's version.
function settingsPage(fam) {
  const st = status(), save = (patch, ok = "Saved.") => api("/options", "POST", patch).then(() => st("ok", ok), (e) => st("bad", e.message));
  const sw = (label, sub, on, patch) => h("label", { class: "fld chk" }, check(on, (c) => save(patch(c))), h("span", {}, label, sub ? h("small", {}, sub) : null));
  const hist = select([[0, "Off"], [1, "1 day"], [3, "3 days"], [7, "7 days"], [14, "14 days"]], fam.history_days ?? 7, (x) => save({ history_days: Number(x) }, Number(x) ? `Keeping ${x} days.` : "History off and cleared."));
  const about = h("p", { class: "mut" }, companionLine(fam.companion?.version, fam.latest?.companion?.version, fam.latest?.checked ? ago(fam.latest.checked) : ""));
  return [
    accountSection("Signing in", true),
    h("h2", {}, "For all phones"),
    h("div", { class: "card" },
      sw("Allow updates from here", "Off until you switch it on, so nobody presses it by accident. Core software on each phone uses this.", fam.updates_enabled, (c) => ({ updates_enabled: c })),
      sw("Put the app store on new phones", "Aurora Store, from Google Play, with no Google account.", fam.app_store_auto !== false, (c) => ({ app_store_auto: c })),
      sw("Put Spotify on phones once connected", "The Spotify app is put on the phone by itself once Spotify is signed in.", fam.spotify_app_auto !== false, (c) => ({ spotify_app_auto: c })),
      h("label", { class: "fld" }, h("span", {}, "Keep location history", h("small", {}, "Positions are kept in your own companion for this many days, then deleted.")), hist),
      st.el),
    h("h2", {}, "Text messages"),
    smsCard(fam),
    h("h2", {}, "Home Assistant"),
    homeAssistantCard(),
    h("h2", {}, "About"),
    h("div", { class: "card" }, about,
      h("div", { class: "row" }, h("button", { on: { click: () => api("/check-updates", "POST", {}).then(render, () => {}) } }, "Check for a newer release"), h("a", { href: "/guide" }, "Guide and help"))),
  ];
}

// Home Assistant keys: each lets the Home Assistant add-on read the phones (and, with "switch modes", change a phone's mode). The key is shown
// once, when it is made, and is kept only in this page's memory: it is never stored in the browser.
function homeAssistantCard() {
  const list = h("div", {}, h("p", { class: "mut" }, "Loading..."));
  const made = h("div", {}), msg = h("p", { class: "bad" });
  const name = h("input", { value: "Home Assistant", maxlength: "40", "aria-label": "Name of the key" });
  const scope = select([["control", "Read, switch modes and track"], ["read", "Read only"]], "control", () => {}, { "aria-label": "What the key may do" });
  const fail = (e) => { msg.textContent = e.message; };
  async function draw() {
    msg.textContent = "";
    try {
      const keys = await api("/tokens");
      list.replaceChildren(...(keys.length ? keys.map((k) => h("div", { class: "row" },
        h("span", {}, `${k.name}: ${k.scope === "control" ? "read and switch modes" : "read only"}. Created ${ago(k.created)}; last used ${ago(k.last_used)}.`),
        h("button", { on: { click: async () => { if (!confirm(`Remove the key "${k.name}"? Home Assistant will stop working with it.`)) return; try { await api("/tokens/remove", "POST", { id: k.id }); made.replaceChildren(); draw(); } catch (e) { fail(e); } } } }, "Remove"))) : [h("p", { class: "mut" }, "No keys yet.")]));
    } catch (e) { list.replaceChildren(h("p", { class: "bad" }, e.message)); }
  }
  const showOnce = (r) => {
    const copied = h("p", { class: "mut", "aria-live": "polite" }), box = h("input", { readonly: true, value: r.key, "aria-label": "The new key" });
    return h("div", { class: "card" }, h("strong", {}, `Key "${r.name}" is ready`),
      h("p", {}, "In the Home Assistant add-on, enter this key and this companion address: ", h("strong", {}, location.origin), "."),
      h("div", { class: "row" }, box, h("button", { on: { click: async () => { box.select(); try { await navigator.clipboard.writeText(r.key); copied.textContent = "Copied."; } catch { copied.textContent = "Copying did not work: select the key and copy it yourself."; } } } }, "Copy key")), copied,
      h("p", {}, h("strong", {}, "This key will not be shown again."), " Copy it now. If you lose it, remove it here and make a new one."),
      h("button", { on: { click: () => made.replaceChildren() } }, "Done"));
  };
  const create = h("button", { class: "pri", on: { click: async () => {
    msg.textContent = ""; made.replaceChildren();
    try { const r = await api("/tokens", "POST", { name: name.value.trim(), scope: scope.value }); made.replaceChildren(showOnce(r)); draw(); } catch (e) { fail(e); }
  } } }, "Create key");
  draw();
  return h("div", { class: "card" },
    h("p", { class: "mut" }, "Home Assistant can show each phone's mode, battery, last check-in and last known place. A key that can switch modes also lets it force a phone into a mode or return it to the timetable, the same as \"Mode now\" on a phone's page. A key can do nothing else, and can be removed at any time."),
    list, made,
    h("div", { class: "row" }, field("Name", name), field("Access", scope), create), msg);
}

// Add a phone: the one-time code and address, shown in the slot the page gives.
async function addPhone(slot) {
  const e = await api("/enrol/new", "POST"), p = await enrolPayload({ host: location.host, token: e.token, serverKey: e.serverKey });
  slot.replaceChildren(h("div", { class: "card" }, h("strong", {}, "Add a phone"), h("p", { class: "mut" }, "On the child's phone open Phone Guard and scan this, or type the address and code. It works for about 10 minutes."),
    h("div", { class: "qr", html: qrSvg(p.qr) }), h("p", { class: "mut" }, "Address"), h("div", { class: "big" }, p.address), h("p", { class: "mut" }, "Code"), h("div", { class: "big" }, p.code)));
}

// A phone waiting to be approved: the four digits it shows must be typed here.
function pairingCard(p) {
  const input = h("input", { class: "code", inputmode: "numeric", maxlength: "4", "aria-label": "Four digits shown on the phone" }), msg = h("p", { class: "mut" });
  return h("div", { class: "card" }, h("strong", {}, `New phone: ${p.model || "A phone"}`), h("p", { class: "mut" }, "Type the 4 digits the phone is showing. This checks you are approving the phone in your hand."),
    h("div", { class: "row" }, input, h("button", { class: "pri", on: { click: async () => { try { const r = await api(`/pairings/${p.id}/confirm`, "POST", { match: input.value.trim() }); showRecovery(r.recoveryKey); } catch (e) { msg.textContent = e.message === "numbers do not match" ? "Those digits do not match the phone." : e.message; msg.className = "bad"; } } } }, "Approve")), msg);
}

function showRecovery(k) {
  onHome = false;
  $app.replaceChildren(h("h2", {}, "Phone approved"), h("p", {}, "Write down this recovery key and keep it somewhere safe. It is shown only once and lets you take back control if you lose this page."), h("div", { class: "key" }, k), h("button", { class: "pri", on: { click: render } }, "I have saved it"));
}

async function spotifyCallback() {
  $app.replaceChildren(h("p", { class: "mut" }, "Finishing the Spotify sign-in..."));
  try {
    const q = new URLSearchParams(location.search), saved = JSON.parse(sessionStorage.getItem("pgSpotify") ?? "null");
    if (q.get("error")) throw new Error("Spotify said: " + q.get("error"));
    if (!saved || q.get("state") !== saved.state) throw new Error("This sign-in did not start on this page. Please try again from the phone's settings.");
    const refreshToken = await exchangeCode({ clientId: saved.clientId, origin: location.origin, code: q.get("code"), verifier: saved.verifier });
    await storeRefreshToken({ api, did: saved.did, refreshToken }); sessionStorage.removeItem("pgSpotify");
    $app.replaceChildren(h("h2", {}, "Spotify connected"), h("p", {}, "The key was locked so only the phone can read it. The phone collects it at its next check-in."), h("a", { href: "/" }, "Back to your phones"));
  } catch (e) { $app.replaceChildren(h("h2", {}, "Spotify did not connect"), h("p", { class: "bad" }, e.message), h("a", { href: "/" }, "Back")); }
}

// A one-time add-a-device link pasted into a tab that is already open: the address only changes after the #, so the page does not reload by itself.
addEventListener("hashchange", () => { const iv = /[#&]add=([\w-]+)/.exec(location.hash); if (iv) { invite = iv[1]; history.replaceState(null, "", location.pathname); render(); } });
if (location.pathname === "/spotify/callback") { if (key) spotifyCallback(); else $app.append(signIn()); } else render();
// the family page looks every 15 seconds, and every 10 while a phone is being tracked or waited for
let waited = 0;
setInterval(() => {
  waited += 5000;
  if (!key || !onHome || document.visibilityState !== "visible") return;
  if (family?.el.isConnected) { if (Date.now() - homeLooked >= (family.busy() ? 9500 : 14500)) refreshHome(); }
  else if (waited >= 15000 && !document.activeElement?.matches("input,select,textarea") && !document.querySelector("details.sec[open]")) { waited = 0; render(); }
}, 5000);
