// The buttons for "Track now", shared by the family page and a phone's own page.
import { h } from "/ui.js";
import { followText, canFollow, countdown, CHOICES, DEFAULT_MIN, CHOOSING_NOTE, FOLLOW_APP } from "/follow-text.js";

// the countdowns tick by themselves between refreshes
setInterval(() => { for (const el of document.querySelectorAll("[data-until]")) el.textContent = `Tracking · ${countdown(Number(el.dataset.until) - Date.now())} left`; }, 1000);

/** Opens the parent's own texting app with the wake text typed in; pressing send is the parent's part. Asks for the phone's number the first time. */
export async function textAwake({ api, did, name }) {
  let r;
  try { r = await api(`/devices/${did}/wake/code`, "POST", {}); }
  catch (e) {
    if (!/number first/.test(e.message)) throw e;
    const n = prompt(`${name}'s phone number (the SIM that is in the phone):`); if (!n) return false;
    await api(`/devices/${did}/wake`, "POST", { number: n }); r = await api(`/devices/${did}/wake/code`, "POST", {});
  }
  const ios = /iPhone|iPad|iPod/.test(navigator.userAgent);
  location.href = `sms:+${r.number}${ios ? "&" : "?"}body=${encodeURIComponent(r.text)}`;
  return true;
}

/** After a request the phone has to fetch: if the companion could not wake the phone itself (no text service) and it will not check in for a while, offer the parent's own phone. */
export async function offerWake({ api, did, name, wake, what = "quick tracking" }) {
  if (!wake?.offer) return false;
  if (!confirm(`${name}'s phone will not check in for about ${wake.minutes} min. Wake by text for ${what}? Your texting app opens with the message ready: press send.`)) return false;
  return textAwake({ api, did, name });
}

/**
 * { api, did, name, follow, lastSeen, version, choosing, setChoosing(bool), changed() } gives { buttons: [...], status: element|null }.
 * `choosing` is whether the lengths are being offered; the caller keeps it, so that a refresh does not close them.
 */
export function followControls({ api, did, name, follow, lastSeen, version, choosing, setChoosing, changed }) {
  const t = followText(follow, lastSeen), problem = h("div", { class: "bad small", role: "alert" });
  const send = (sub, body) => async (e) => { const b = e.currentTarget; b.disabled = true; problem.textContent = ""; try { const r = await api(`/devices/${did}${sub}`, "POST", body); setChoosing(false); await changed(); if (sub === "/follow") await offerWake({ api, did, name, wake: r?.wake }); } catch (err) { problem.textContent = err.message; b.disabled = false; } };
  const button = (text, onclick, pri, label) => h("button", { class: pri ? "pri" : "", "aria-label": label ?? null, on: { click: onclick } }, text);
  const tag = t.tag ? h("span", { class: `ftag ${t.kind}`, ...(t.kind === "tracking" ? { "data-until": follow.until } : {}) }, t.tag) : null;
  let buttons = [], status = null;
  if (t.kind === "tracking") buttons = [follow.mins < 180 ? button("+15 min", send("/follow/extend", { minutes: 15 })) : null, button("Stop", send("/follow/stop", {}), true, `Stop tracking ${name}`)];
  else if (t.kind === "waiting") buttons = [button("Cancel", send("/follow/stop", {}), false, `Cancel tracking ${name}`)];
  else if (t.kind === "idle") {
    if (!canFollow(version)) status = h("div", { class: "mut small" }, `Update this phone's app (${FOLLOW_APP} or newer) to use Track now.`);
    else if (choosing) status = h("div", { class: "fchoose" }, h("strong", {}, `Track ${name} for`),
      h("div", { class: "row" }, CHOICES.map((m) => button(`${m} min`, send("/follow", { minutes: m }), m === DEFAULT_MIN)), button("Not now", async () => { setChoosing(false); await changed(); })),
      h("div", { class: "mut small" }, CHOOSING_NOTE));
    else buttons = [button("Track now", async () => { setChoosing(true); await changed(); }, true, `Track ${name} now`)];
  }
  const note = t.note ? h("div", { class: "mut small" }, t.note) : null;
  return { buttons: buttons.filter(Boolean), status: h("div", { class: "fstatus" }, tag, note, status, problem) };
}
