// What the family page shows for each phone, and where the pictures go on the map. Pure, so it is tested.
import { describe, ago, metres } from "./location-text.js";

export const initials = (name) => String(name ?? "").split(/[^\p{L}\p{N}]+/u).filter(Boolean).slice(0, 2).map((w) => [...w][0].toUpperCase()).join("") || "?";

/** One phone, from a line of /api/devices. `marker` is null when there is no position to draw; the card then says why. */
export function cardFor(d, now = Date.now()) {
  const loc = d.location ?? {}, name = d.name || d.model || "Phone";
  const said = describe({ fix: loc.fix ?? null, tries: loc.tries ?? [], lastSeen: d.last_seen, expected: loc.expected !== false, every: loc.every ?? 15, now });
  const fix = loc.fix ?? null, age = fix ? ago(fix[0], now) : "";
  // greyed on the map: not the position now (no new one could be had, no contact, or location is off in this mode)
  const old = said.level === "bad" || said.level === "off";
  const short = said.level === "off" ? (fix ? `Location off · last ${age}` : "Location off")
    : said.short === "No contact" ? "Not checking in" : said.short === "Old" ? `Old: ${age}` : said.short === "Unavailable" ? "Location unavailable" : said.short === "None yet" ? "No position yet"
      : `${fix[3] > 100 ? "About " : ""}${metres(fix[3])} · ${age}`;
  const battery = typeof d.state?.battery === "number" ? d.state.battery : null;
  const live = d.follow?.state === "tracking" || d.follow?.state === "stopping";
  return {
    live, trail: live ? (d.follow.trail ?? []).map((p) => [p[1], p[2]]) : [], follow: d.follow ?? { state: "none" }, lastSeen: d.last_seen ?? null, version: d.state?.version ?? "",
    did: d.did, name, colour: d.badge?.colour, pic: d.badge?.pic ?? null, initials: initials(name),
    level: said.level, line: said.line, detail: said.detail, short,
    checked: d.last_seen ? `Checked in ${ago(d.last_seen, now)}` : "Has not checked in",
    battery: battery === null ? null : `Battery ${battery}%${d.plugged ? ", charging" : ""}`, low: battery !== null && battery <= 20 && !d.plugged,
    mode: d.mode_name ? `${d.mode_name}${d.override ? " (forced)" : d.boost ? " (boost)" : ""}` : "",
    marker: fix ? { lat: fix[1], lon: fix[2], acc: fix[3], old, live: live && !old, label: old || live ? `${name} · ${age}` : name } : null,
  };
}

// A picture's box around its centre: the face (radius 25) with its name above it.
const boxAt = (x, y, label) => { const half = Math.max(29, (String(label).length * 7.5 + 16) / 2); return { l: x - half, r: x + half, t: y - 49, b: y + 28 }; };
const overlap = (a, b) => a.l < b.r && b.l < a.r && a.t < b.b && b.t < a.b;
// where a picture may stand, relative to its position, best first: straight above, then fanning out, then further away and below
const PLACES = [[0, -64], [-66, -58], [66, -58], [-96, -8], [96, -8], [0, -146], [-100, -112], [100, -112], [-76, 70], [76, 70], [0, 78], [-170, -40], [170, -40], [-150, -130], [150, -130], [0, -228]];

/**
 * Where each picture stands so that phones close together do not hide each other: `points` are the positions on screen [{ x, y, label }], the answer an
 * offset [dx, dy] for each, in the same order. A picture avoids the others, every position's own dot, and (when `size` is given) the map's edges.
 */
export function placePins(points, size = null) {
  const taken = [], dots = points.map((p) => ({ l: p.x - 7, r: p.x + 7, t: p.y - 7, b: p.y + 7 }));
  return points.map((p) => {
    const fits = ([dx, dy], edges) => { const box = boxAt(p.x + dx, p.y + dy, p.label); return !taken.some((t) => overlap(box, t)) && !dots.some((d) => overlap(box, d)) && (!edges || !size || (box.l >= 0 && box.r <= size.w && box.t >= 0 && box.b <= size.h)); };
    const at = PLACES.find((c) => fits(c, true)) ?? PLACES.find((c) => fits(c, false)) ?? PLACES[0];
    taken.push(boxAt(p.x + at[0], p.y + at[1], p.label));
    return at;
  });
}
