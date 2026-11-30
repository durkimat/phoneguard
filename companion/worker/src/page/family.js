// The main page: every phone on one map, with its key details beside the others. It is brought up to date in place: the map keeps the view the
// parent chose until they ask for everyone, or choose a phone.
import { TILE_URL, TILE_OPTIONS } from "/map-tiles.js";
import { h } from "/ui.js";
import { cardFor, placePins } from "/family-model.js";
import { face } from "/face.js";
import { followControls } from "/follow-controls.js";

const SVG = "http://www.w3.org/2000/svg";

// a picture on a stalk, standing [dx, dy] from the position the marker is anchored at
function pinElement(c) {
  const el = h("div", { class: `pin${c.marker.old ? " old" : ""}${c.marker.live ? " live" : ""}`, style: `--c:${c.marker.old ? "#6f6f6f" : c.colour}` });
  const svg = document.createElementNS(SVG, "svg"), line = document.createElementNS(SVG, "line");
  svg.setAttribute("class", "stalk"); line.setAttribute("x1", "0"); line.setAttribute("y1", "0"); svg.append(line);
  const head = h("div", { class: "head" }, h("div", { class: "tagname" }, c.marker.label), face({ ...c, colour: c.marker.old ? "#6f6f6f" : c.colour }, 50));
  el.append(svg, head);
  el.stand = ([dx, dy]) => { line.setAttribute("x2", String(dx)); line.setAttribute("y2", String(dy)); head.style.left = `${dx}px`; head.style.top = `${dy}px`; };
  return el;
}

export function familyView({ open, api, changed }) {
  const mapDiv = h("div", { class: "family-map", role: "img", "aria-label": "Map showing where each phone is" });
  const mapNote = h("p", { class: "mut" });
  const cardsBox = h("div", { class: "family-cards" });
  const fitButton = h("button", { on: { click: () => fit() } }, "Fit everyone");
  const el = h("div", {}, h("div", { class: "row" }, h("h2", { style: "margin:0;flex:1" }, "Family"), fitButton), mapDiv, mapNote, cardsBox);
  let L = null, map = null, cards = [], selected = null, fitted = false, loading = null;
  const layers = new Map();   // did -> { circle, dot, pin, el, key }
  const trails = new Map();   // did -> the line of where a tracked phone has been since tracking began
  const choosing = new Set();   // phones whose "how long" buttons are open

  const where = (c) => [c.marker.lat, c.marker.lon];
  function fit() {
    if (!map) return;
    const shown = cards.filter((c) => c.marker); if (!shown.length) return;
    const bounds = L.latLng(where(shown[0])).toBounds(1);
    for (const c of shown) bounds.extend(L.latLng(where(c)).toBounds(Math.max(2, c.marker.acc * 2)));
    map.fitBounds(bounds, { paddingTopLeft: [50, 110], paddingBottomRight: [50, 40], maxZoom: 16, animate: false });
    arrange();
  }
  function arrange() {
    if (!map) return;
    const shown = cards.filter((c) => c.marker && layers.has(c.did)).sort((a, b) => (b.did === selected) - (a.did === selected));
    const size = map.getSize();
    const at = placePins(shown.map((c) => { const p = map.latLngToContainerPoint(where(c)); return { x: p.x, y: p.y, label: c.marker.label }; }), { w: size.x, h: size.y });
    shown.forEach((c, i) => layers.get(c.did).el.stand(at[i]));
  }
  function drawTrails() {
    for (const [did, line] of trails) if (!cards.some((c) => c.did === did && c.trail.length > 1)) { line.remove(); trails.delete(did); }
    for (const c of cards.filter((x) => x.trail.length > 1)) {
      if (trails.has(c.did)) trails.get(c.did).setLatLngs(c.trail);
      else trails.set(c.did, L.polyline(c.trail, { color: c.colour, weight: 4, opacity: 0.85, interactive: false }).addTo(map));
    }
  }
  function drawMap() {
    if (!map) return;
    drawTrails();
    // while one phone is chosen and being tracked, the map follows it if it nears the edge
    const followed = cards.find((c) => c.did === selected && c.live && c.marker);
    if (followed && !map.getBounds().pad(-0.15).contains(where(followed))) map.panTo(where(followed), { animate: false });
    for (const [did, l] of layers) if (!cards.some((c) => c.did === did && c.marker)) { [l.circle, l.dot, l.pin].forEach((x) => x.remove()); layers.delete(did); }
    for (const c of cards.filter((x) => x.marker)) {
      const key = JSON.stringify([c.marker, c.colour, c.pic, c.initials]), had = layers.get(c.did);
      if (had?.key === key) continue;
      if (had) [had.circle, had.dot, had.pin].forEach((x) => x.remove());
      const colour = c.marker.old ? "#6f6f6f" : c.colour, pinEl = pinElement(c);
      const circle = L.circle(where(c), { radius: Math.max(1, c.marker.acc), color: colour, weight: 1.5, dashArray: c.marker.old ? "5 4" : null, fillColor: colour, fillOpacity: 0.12, interactive: false }).addTo(map);
      const dot = L.circleMarker(where(c), { radius: 6, color: "#fff", weight: 2.5, fillColor: colour, fillOpacity: 1, interactive: false }).addTo(map);
      const pin = L.marker(where(c), { icon: L.divIcon({ className: "pin-holder", html: pinEl, iconSize: [0, 0], iconAnchor: [0, 0] }), keyboard: false, zIndexOffset: c.did === selected ? 1000 : 0 }).addTo(map).on("click", () => choose(c.did));
      layers.set(c.did, { circle, dot, pin, el: pinEl, key });
    }
    arrange();
  }
  // choosing a phone centres the map on it; choosing the chosen one again opens its page
  function choose(did) {
    if (selected === did) return open(did);
    selected = did;
    const c = cards.find((x) => x.did === did);
    for (const [id, l] of layers) l.pin.setZIndexOffset(id === did ? 1000 : 0);
    if (map && c?.marker) { map.setView(where(c), Math.max(map.getZoom(), 15), { animate: false }); arrange(); }
    drawCards();
    if (c?.marker && mapDiv.getBoundingClientRect().bottom < 120) mapDiv.scrollIntoView({ block: "start", behavior: "smooth" });
  }
  function drawCards() {
    const focused = document.activeElement?.closest?.(".fcard")?.dataset.did;
    cardsBox.replaceChildren(...cards.map((c) => {
      const track = followControls({ api, did: c.did, name: c.name, follow: c.follow, lastSeen: c.lastSeen, version: c.version, choosing: choosing.has(c.did),
        setChoosing: (on) => (on ? choosing.add(c.did) : choosing.delete(c.did)), changed });
      return h("div", { class: `fcard${selected === c.did ? " sel" : ""}${c.live ? " live" : ""}`, style: `--c:${c.colour}`, "data-did": c.did, on: { click: (e) => { if (!e.target.closest("button")) choose(c.did); } } },
        h("button", { class: "fwho", "aria-pressed": String(selected === c.did), on: { click: () => choose(c.did) } }, face(c, 44), h("strong", {}, c.name)),
        h("div", { class: "fbody" },
          h("strong", { class: "narrow" }, c.name),
          h("div", { class: `fline wide ${c.level === "bad" ? "bad" : ""}` }, c.line), h("div", { class: `fline narrow ${c.level === "bad" ? "bad" : ""}` }, c.short),
          c.alert ? h("div", { class: "bad small" }, c.alert) : null,
          h("div", { class: "mut wide" }, c.detail && c.level === "bad" ? c.detail : c.checked),
          h("div", { class: "mut" }, h("span", { class: "narrow-inline" }, c.checked, c.battery ? " · " : ""), c.battery ? h("span", { class: c.low ? "bad" : "" }, c.battery) : null),
          c.mode ? h("div", { class: "mut wide" }, c.mode) : null),
        track.status,
        h("div", { class: "facts" }, track.buttons, h("button", { on: { click: () => open(c.did) } }, "Open")));
    }));
    if (focused) cardsBox.querySelector(`[data-did="${CSS.escape(focused)}"] .fwho`)?.focus({ preventScroll: true });
  }

  /** New details from the companion. [alerts]: did -> the location warning's words. */
  function update(list, alerts = {}) {
    cards = list.map((d) => ({ ...cardFor(d), alert: alerts[d.did] ?? null }));
    if (selected && !cards.some((c) => c.did === selected)) selected = null;
    drawCards();
    const any = cards.some((c) => c.marker);
    mapDiv.hidden = !any; fitButton.hidden = !any || cards.length < 2;
    mapNote.textContent = any ? "Each circle is the location source's own estimate: the phone is often inside it, but can be outside. A grey picture shows an older position. Map pictures come from OpenStreetMap."
      : "No positions to show yet. Switch Location on for a mode (open a phone, Timetable, Mode settings).";
    if (!any) return;
    loading ??= import("/map.js").then((m) => { L = m.default; });
    loading.then(() => requestAnimationFrame(() => {
      if (!mapDiv.isConnected || !cards.some((c) => c.marker)) return;
      if (!map) {
        map = L.map(mapDiv, { zoomControl: true, scrollWheelZoom: false });
        map.setView(where(cards.find((c) => c.marker)), 14);
        L.tileLayer(TILE_URL, TILE_OPTIONS).addTo(map);
        map.on("zoomend moveend resize", arrange);
      }
      map.invalidateSize({ animate: false });
      drawMap();
      if (!fitted) { fitted = true; fit(); }
    })).catch(() => { mapNote.textContent = "The map could not be loaded."; });
  }

  /** Whether any phone is waiting to be tracked or being tracked: the page then looks more often. */
  const busy = () => cards.some((c) => c.follow.state === "waiting" || c.live);

  return { el, update, busy };
}
