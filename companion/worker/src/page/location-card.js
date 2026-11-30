// Where the phone is, on its page: what happened in words, and the newest position on a map with a circle as big as its uncertainty.
import { h } from "/ui.js";
import { describe, sourcesLine, metres } from "/location-text.js";

/** The position drawn on a Leaflet map: a dot, and the circle the phone is somewhere inside. */
export function drawPosition(L, map, fix, { bad = false } = {}) {
  const at = [fix[1], fix[2]], colour = bad ? "#8a6d00" : "#185fa5";
  const circle = L.circle(at, { radius: Math.max(1, fix[3]), color: colour, weight: 1, fillColor: colour, fillOpacity: 0.15 }).addTo(map);
  L.circleMarker(at, { radius: 7, color: "#fff", weight: 3, fillColor: colour, fillOpacity: 1 }).addTo(map);
  return circle;
}

export function locationCard({ view, expected, every, name }) {
  const fix = view.device.fix, tries = view.device.tries ?? [];
  const now = describe({ fix, tries, lastSeen: view.device.last_seen, expected, every });
  const sources = sourcesLine(tries[tries.length - 1]?.src ?? view.device.sources);
  const mapDiv = fix ? h("div", { class: "where-map", role: "img", "aria-label": `Map: ${name} was within ${metres(fix[3])} of the marked spot` }) : null;
  const card = h("div", { class: "card where" }, h("strong", {}, `Where ${name} is`),
    h("p", { class: now.level === "bad" ? "bad" : "", style: "font-weight:500" }, now.line), now.detail ? h("p", { class: "mut" }, now.detail) : null,
    mapDiv,
    fix ? h("p", { class: "mut" }, "The circle is the location source's own estimate of how accurate it is: the phone is often inside it, but can be outside, sometimes well outside. A bigger circle means less certainty. Map pictures come from OpenStreetMap. ",
      h("a", { href: `https://www.openstreetmap.org/?mlat=${fix[1]}&mlon=${fix[2]}#map=16/${fix[1]}/${fix[2]}`, target: "_blank", rel: "noopener noreferrer" }, "Open in OpenStreetMap")) : null,
    sources ? h("p", { class: "mut" }, sources) : null);
  if (mapDiv) import("/map.js").then(({ default: L }) => requestAnimationFrame(() => {
    if (!mapDiv.isConnected) return;   // the page was redrawn meanwhile, or another tab is showing
    const map = L.map(mapDiv, { zoomControl: true, scrollWheelZoom: false });
    map.setView([fix[1], fix[2]], 15);
    L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", { maxZoom: 19, attribution: "© OpenStreetMap contributors" }).addTo(map);
    const circle = drawPosition(L, map, fix, { bad: now.level === "bad" });
    map.fitBounds(circle.getBounds().pad(0.15), { maxZoom: 16 });
  })).catch(() => mapDiv.replaceChildren(h("p", { class: "mut" }, "The map could not be loaded.")));
  return card;
}
