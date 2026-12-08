// The family page's "Needs you" list, built from the answers the page already has (pairings, each phone's view, the companion's newest release).
// Pure, so it is tested. Items for phones carry the tab and focus (the section title) that a tap opens.
export function needsYou({ pairings = [], phones = [], views = {}, companion = null }) {
  const out = [];
  for (const p of pairings) out.push({ kind: "pairing", id: p.id, model: p.model || "A phone" });
  for (const d of phones) {
    const v = views[d.did]; if (!v) continue;
    const name = d.name || d.model || "Phone", apps = v.pending_apps ?? [];
    if (apps.length) out.push({ kind: "apps", did: d.did, name, labels: apps.map((a) => a.label || a.pkg), tab: "apps", focus: "Apps and modes" });
    const ups = (v.software?.rows ?? []).filter((r) => r.state === "available" && !r.job && !r.detail);
    if (ups.length) out.push({ kind: "software", did: d.did, name, names: ups.map((r) => (r.newest ? `${r.name} ${r.newest}` : r.name)), tab: "phone", focus: "Core software" });
  }
  if (companion?.version) out.push({ kind: "companion", version: companion.version, mine: companion.mine ?? "", url: companion.url ?? "" });
  return out;
}
