// The words about a phone's position, for the parent page. Pure, so they are tested: every state has something to say.
export const PRECISE_M = 100;           // a circle bigger than this is called approximate
export const UNSEEN_MS = 45 * 60_000;   // a phone checks in every 15 minutes or so (Android is often late); after this it is "not checked in"

export function ago(t, now = Date.now()) { if (!t) return "never"; const s = Math.max(0, (now - t) / 1000); return s < 90 ? "just now" : s < 5400 ? Math.round(s / 60) + " min ago" : s < 129600 ? Math.round(s / 3600) + " h ago" : Math.round(s / 86400) + " days ago"; }
export const metres = (m) => (m >= 1000 ? `${Math.round(m / 100) / 10} km` : `${Math.max(1, Math.round(m))} m`);
// Android's "combined source" only picks between GPS and a network source, so on a phone without one it is GPS under another name
export const sourceName = (p, src) => (p === "fused" && src?.network === "absent" ? "GPS (passed on by Android)" : { gps: "GPS", network: "network", fused: "Android's combined source" }[p] ?? p ?? "unknown source");

/** How a GPS search's wait went, or "" for a search that did not wait. "m from" compares two readings: it is not the distance from the true position. */
export function settleLine(x) {
  if (!x?.first) return "";
  const { acc, apart, wait } = x.first, how = x.settled ? `Waited ${wait} s after the first GPS fix, until readings agreed.` : `Readings had not settled when time ran out, ${wait} s after the first GPS fix.`;
  return `${how} The first (phone's estimate ${metres(acc)}) was ${apart < 1 ? "less than 1 m" : metres(apart)} from the one sent.`;
}
const when = (t, now) => { const d = new Date(t), time = d.toLocaleTimeString("en-GB", { hour: "2-digit", minute: "2-digit" }); return now - t < 20 * 3600_000 ? time : `${time} on ${d.toLocaleDateString("en-GB", { day: "numeric", month: "short" })}`; };

/** Why a search found nothing new. */
export function reason(x) {
  if (!x) return "";
  if (x.why === "off") return "Location is switched off on the phone.";
  if (x.why === "permission") return "Phone Guard is not allowed to use location on the phone.";
  if (x.why === "no_source") return x.mode === "network" ? "The phone has no working way to find an approximate position (low accuracy does not use GPS)." : "The phone has no source of location switched on.";
  if (x.why === "error") return "The search failed on the phone.";
  const many = (n) => `${n} satellite${n === 1 ? "" : "s"}`;
  // an app from 0.6.12 says how many had a signal; an older one only how many Android listed, which can include ones with no signal at all
  const sats = x.sig !== undefined ? (x.sig === 0 ? " GPS had no signal from any satellite." : ` GPS had a signal from ${many(x.sig)} (strongest ${x.top ?? 0} dB-Hz; roughly, 35 or more is strong and under 25 weak) and could use ${x.used ?? 0}.`)
    : x.seen === undefined ? "" : x.seen === 0 ? " GPS listed no satellites." : ` GPS listed ${many(x.seen)}, some of which may have had no signal, and could use ${x.used ?? 0}.`;
  return `No new position in ${x.secs ?? "the allowed"} seconds.${sats}`;
}

/** "Location sources on this phone: GPS on, network not on this phone, ..." */
export function sourcesLine(src) {
  if (!src) return "";
  const say = { on: "on", off: "switched off", absent: "not on this phone" };
  return "Location sources on this phone: " + [["gps", "GPS"], ["network", "network"], ["fused", "Android's combined"]].filter(([k]) => src[k]).map(([k, n]) => `${n} ${say[src[k]]}`).join(", ") + ".";
}

/**
 * What to tell the parent about where the phone is. [fix] is the newest position held ([time taken, lat, lon, accuracy, source]), [tries] what the phone
 * has said about its searches (oldest first), [lastSeen] its last check-in. Gives { level: "ok"|"rough"|"bad"|"off", short, line, detail }.
 */
export function describe({ fix = null, tries = [], lastSeen = null, expected = true, every = 15, now = Date.now() }) {
  const last = tries?.[tries.length - 1] ?? null;
  const rough = fix && fix[3] > PRECISE_M;
  const where = fix ? `${rough ? "Approximate. " : ""}Phone's estimate: about ${metres(fix[3])} · ${sourceName(fix[4], last?.src)} · taken ${ago(fix[0], now)}` : "";
  const known = fix ? `Last known position: ${ago(fix[0], now)} (phone's estimate: about ${metres(fix[3])}).` : "No position has arrived yet.";
  if (!expected) return { level: "off", short: fix ? ago(fix[0], now) : "Off", line: "Location is off in the current mode.", detail: fix ? known : "Switch it on in Mode settings, Location." };
  // a long reporting interval means long quiet gaps
  if (lastSeen && now - lastSeen > Math.max(UNSEEN_MS, every * 2.5 * 60_000)) return { level: "bad", short: "No contact", line: `Phone hasn't checked in since ${when(lastSeen, now)}.`, detail: known };
  const checked = lastSeen ? `Phone checked in ${ago(lastSeen, now)}.` : "";
  // the latest search is the news when no position taken since it has arrived
  if (last && last.r !== "fresh" && (!fix || fix[0] < last.t - 60_000)) {
    if (!fix) return { level: "bad", short: "Unavailable", line: `Location unavailable. ${reason(last)}`, detail: `${checked} Last tried ${ago(last.t, now)}.` };
    return { level: "bad", short: "Old", line: `Couldn't get a new position. ${known}`, detail: `${reason(last)} Tried ${ago(last.t, now)}. ${checked}` };
  }
  if (!fix) return { level: "bad", short: "None yet", line: "No position has arrived yet.", detail: checked };
  // the wait is told only for the search that found the position shown
  const waited = last && Math.abs((last.taken ?? 0) - fix[0]) < 1000 ? settleLine(last) : "";
  return { level: rough ? "rough" : "ok", short: ago(fix[0], now), line: where, detail: [waited, checked].filter(Boolean).join(" ") };
}
