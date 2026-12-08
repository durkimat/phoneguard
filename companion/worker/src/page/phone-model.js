// The one-line summaries on a phone's home screen (the list of areas) and the places the "still to set up" items go. Pure, so it is tested.

/** Rules: how many days have a timetable, and the base mode's name. */
export function rulesLine(week = {}, baseName = "") {
  const days = Object.values(week ?? {}).filter((d) => Array.isArray(d) && d.length).length;
  if (!days) return "No timetable yet";
  return `${days} ${days === 1 ? "day" : "days"} set${baseName ? ` · base ${baseName}` : ""}`;
}

/** Apps: how many the phone has, and how many are waiting for a decision. */
export function appsLine(total = 0, pending = 0) {
  const base = `${total} ${total === 1 ? "app" : "apps"}`;
  return pending ? `${base} · ${pending} new ${pending === 1 ? "one" : "ones"} waiting for you` : base;
}

/** Services: WhatsApp, email and the family calendars. */
export function servicesLine({ whatsappLinked = false, email = false, calendars = 0 } = {}) {
  return `WhatsApp ${whatsappLinked ? "linked" : "not linked"} · ${email ? "email set" : "no email"} · ${calendars} ${calendars === 1 ? "calendar" : "calendars"}`;
}

/** Software: from the rows of the phone's software table (see hub/software.js). */
export function softwareLine(rows = []) {
  if (!rows.length) return "Not reported yet";
  const count = (f) => rows.filter(f).length;
  const failed = count((r) => r.state === "failed"), available = count((r) => r.state === "available" && !r.job && !r.detail);
  const busy = count((r) => ["queued", "waiting", "downloading", "installing", "restart"].includes(r.state));
  if (failed) return `${failed} failed`;
  if (available) return `${available} ${available === 1 ? "update" : "updates"} available`;
  if (busy) return `${busy} under way`;
  return "Up to date";
}

/** Phone: the screen lock and whether the time is set on the phone. */
export function phoneLine({ lockSet = false, timeLocal = false } = {}) {
  return `Screen lock ${lockSet ? "set" : "not set"} · time ${timeLocal ? "can be set on the phone" : "from the network"}`;
}

/** Where a "still to set up" item opens: a home-screen area, or one service's page (services/whatsapp, ...). */
export const todoArea = (tab) => (tab === "timetable" ? "rules" : tab === "services" ? "services" : `services/${tab}`);

const PLUGS = ["ac", "usb", "wireless", ""], NETS = ["wifi", "mobile", "none"], RINGERS = ["normal", "vibrate", "silent"];
/** The phone's live status from its sync state (charging, plug, net, alarm, ringer), each only when it is one of the values the phone sends; else null. Older phones send none. */
export function phoneStatus(state = {}) {
  const o = state && typeof state === "object" ? state : {};
  return {
    charging: typeof o.charging === "boolean" ? o.charging : null,
    plug: PLUGS.includes(o.plug) ? o.plug : null,
    net: NETS.includes(o.net) ? o.net : null,
    alarm: Number.isSafeInteger(o.alarm) && o.alarm > 0 ? o.alarm : null,
    ringer: RINGERS.includes(o.ringer) ? o.ringer : null,
  };
}
