// Where the phone is, on its page: what happened in words, and the newest position on a map with a circle as big as its uncertainty.
import { TILE_URL, TILE_OPTIONS } from "/map-tiles.js";
import { h } from "/ui.js";
import { describe, sourcesLine, settleLine, metres } from "/location-text.js";
import { followControls } from "/follow-controls.js";

/** The position drawn on a Leaflet map: a dot, and the circle the phone is somewhere inside. */
export function drawPosition(L, map, fix, { bad = false } = {}) {
  const at = [fix[1], fix[2]], colour = bad ? "#8a6d00" : "#185fa5";
  const circle = L.circle(at, { radius: Math.max(1, fix[3]), color: colour, weight: 1, fillColor: colour, fillOpacity: 0.15 }).addTo(map);
  circle.dot = L.circleMarker(at, { radius: 7, color: "#fff", weight: 3, fillColor: colour, fillOpacity: 1 }).addTo(map);
  return circle;
}

/** The card on a phone's page. While a request to track is waiting or running it looks again every 10 seconds by itself. */
export function locationCard({ api, did, view, expected, every, name }) {
  const box = h("div", { class: "card where" });
  let choosing = false, map = null, L = null, layers = [], current = view, sized = false;
  const words = h("div", {}), mapDiv = h("div", { class: "where-map", role: "img" }), foot = h("div", {}), track = h("div", {});
  box.append(h("strong", {}, `Where ${name} is`), words, track, mapDiv, foot);

  // the recent GPS searches side by side, to judge whether waiting helps; it stays open across redraws
  let waitsOpen = false;
  function waits(tries) {
    const rows = tries.filter((x) => x.first).slice(-8).reverse();
    if (!rows.length) return null;
    const at = (t) => new Date(t).toLocaleString("en-GB", { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" });
    return h("details", { open: waitsOpen || null, on: { toggle: (e) => (waitsOpen = e.target.open) } }, h("summary", { class: "mut" }, "How recent GPS searches settled"),
      ...rows.map((x) => h("p", { class: "mut" }, `${at(x.t)}: sent with phone's estimate ${metres(x.acc ?? 0)}. ${settleLine(x)}`)));
  }

  const changed = async () => { try { current = await api(`/devices/${did}/view`); } catch { /* the next look may work */ } draw(); };
  function draw() {
    const fix = current.device.fix, tries = current.device.tries ?? [], follow = current.follow ?? { state: "none" };
    const live = follow.state === "tracking" || follow.state === "stopping";
    const now = describe({ fix, tries, lastSeen: current.device.last_seen, expected: expected || live, every: live ? 0 : every });
    words.replaceChildren(h("p", { class: now.level === "bad" ? "bad" : "", style: "font-weight:500" }, now.line), now.detail ? h("p", { class: "mut" }, now.detail) : null);
    const c = followControls({ api, did, name, follow, lastSeen: current.device.last_seen, version: current.device.version, choosing, setChoosing: (on) => (choosing = on), changed });
    track.replaceChildren(c.status, h("div", { class: "row" }, c.buttons));
    const sources = sourcesLine(tries[tries.length - 1]?.src ?? current.device.sources);
    foot.replaceChildren(...[fix ? h("p", { class: "mut" }, "The circle is the location source's own estimate of how accurate it is: the phone is often inside it, but can be outside, sometimes well outside. A bigger circle means less certainty. Map pictures come from OpenStreetMap. ",
      h("a", { href: `https://www.openstreetmap.org/?mlat=${fix[1]}&mlon=${fix[2]}#map=16/${fix[1]}/${fix[2]}`, target: "_blank", rel: "noopener noreferrer" }, "Open in OpenStreetMap")) : null,
      sources ? h("p", { class: "mut" }, sources) : null, waits(tries)].filter(Boolean));
    mapDiv.hidden = !fix;
    if (!fix) return;
    mapDiv.setAttribute("aria-label", `Map: the marked spot is where ${name} was found, with the phone's estimate of about ${metres(fix[3])}`);
    import("/map.js").then((m) => requestAnimationFrame(() => {
      if (!mapDiv.isConnected) return;   // the page was redrawn meanwhile, or another tab is showing
      L = m.default;
      if (!map) { map = L.map(mapDiv, { zoomControl: true, scrollWheelZoom: false }); map.setView([fix[1], fix[2]], 15); L.tileLayer(TILE_URL, TILE_OPTIONS).addTo(map); }
      map.invalidateSize({ animate: false });
      layers.forEach((x) => x.remove()); layers = [];
      if (live && follow.trail?.length > 1) layers.push(L.polyline(follow.trail.map((p) => [p[1], p[2]]), { color: "#185fa5", weight: 4, interactive: false }).addTo(map));
      const circle = drawPosition(L, map, fix, { bad: now.level === "bad" }); layers.push(circle.dot, circle);
      if (!sized) { sized = true; map.fitBounds(circle.getBounds().pad(0.15), { maxZoom: 16, animate: false }); }
      else if (!map.getBounds().pad(-0.1).contains([fix[1], fix[2]])) map.panTo([fix[1], fix[2]], { animate: false });
    })).catch(() => mapDiv.replaceChildren(h("p", { class: "mut" }, "The map could not be loaded.")));
  }
  let shown = false;
  const look = setInterval(() => {
    if (!box.isConnected) { if (shown) clearInterval(look); return; }
    shown = true;
    const s = current.follow?.state;
    if (document.visibilityState === "visible" && (s === "waiting" || s === "tracking" || s === "stopping")) changed();
  }, 10_000);
  draw();
  return box;
}
