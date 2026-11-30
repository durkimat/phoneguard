// The map's background pictures, in one place because OpenStreetMap's rules apply to every one of them (operations.osmfoundation.org/policies/tiles).
// The page sends no "Referer" anywhere (worker.js), but OpenStreetMap requires one and refuses maps without it. For these pictures only, the browser
// sends the companion's address and nothing more ("origin": no path, key or names). The owner agreed to that on 2026-11-30.
export const TILE_URL = "https://tile.openstreetmap.org/{z}/{x}/{y}.png";
export const TILE_OPTIONS = { maxZoom: 19, attribution: "© OpenStreetMap contributors", referrerPolicy: "origin" };
