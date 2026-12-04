// Updates for the apps that come inside the phone's image and carry much of its exposure: the web view, the location services and the keyboard.
// The newest versions are listed in a release's release.json (companion/image-apps.json). The phone says which it has and who signed each; an update
// is offered only when the listed one is newer and signed by the same key. Android itself refuses any other signature, whatever is sent.
export const IMAGE_APPS = {
  "com.android.webview": { name: "Web view", sources: [] },
  "com.google.android.gms": { name: "Location services (microG)", sources: ["https://github.com/microg/GmsCore/releases/download/"] },
  "io.github.sspanak.tt9": { name: "T9 keyboard", sources: ["https://github.com/sspanak/tt9/releases/download/"] },
};
const MAX_BYTES = 400 * 1024 * 1024;
const HEX = /^[0-9a-f]{64}$/;
const text = (v, n) => String(v ?? "").replace(/[\u0000-\u001f\u007f]+/g, " ").trim().slice(0, n);
const whole = (v) => (Number.isSafeInteger(v) && v > 0 ? v : 0);

/** The entries of a release's list that are well formed and fetched from this project's releases or the app's own. */
export function cleanImageApps(list, repo = "https://github.com/durkimat/phoneguard/") {
  const out = [];
  for (const e of Array.isArray(list) ? list.slice(0, 12) : []) {
    const app = Object.hasOwn(IMAGE_APPS, e?.pkg) ? IMAGE_APPS[e.pkg] : null;
    if (!app || out.some((x) => x.pkg === e.pkg && x.signer === e.signer)) continue;
    const from = [repo + "releases/download/", ...app.sources];
    if (typeof e.url !== "string" || !from.some((p) => e.url.startsWith(p)) || e.url.includes("..")) continue;
    if (!HEX.test(String(e.sha256)) || !HEX.test(String(e.signer)) || !whole(e.versionCode) || !text(e.versionName, 40)) continue;
    if (!whole(e.size) || e.size > MAX_BYTES) continue;
    out.push({ pkg: e.pkg, versionCode: e.versionCode, versionName: text(e.versionName, 40), url: e.url, sha256: e.sha256, signer: e.signer, size: e.size });
  }
  return out;
}

/** What the phone said it has: state.imageApps = [{pkg, c: version code, v: version name, s: signer's SHA-256}]. */
export function reportedImageApps(state) {
  return (Array.isArray(state?.imageApps) ? state.imageApps.slice(0, 12) : []).filter((a) => Object.hasOwn(IMAGE_APPS, a?.pkg) && whole(a.c) && HEX.test(String(a.s)))
    .map((a) => ({ pkg: a.pkg, c: a.c, v: text(a.v, 40), s: a.s }));
}

/** A line for each such app on the phone: what it has, and the newer version there is for it ("" when none). */
export function imageAppsFor(rt, latest, options) {
  const listed = latest?.imageApps ?? [];
  return reportedImageApps(rt?.state).map((a) => {
    const e = listed.find((x) => x.pkg === a.pkg && x.signer === a.s && x.versionCode > a.c);
    return { pkg: a.pkg, name: IMAGE_APPS[a.pkg].name, installed: a.v, available: e ? e.versionName : "", enabled: Boolean(options?.updates_enabled) };
  });
}

/** The newer version listed for this app on this phone, or null. */
export function imageUpdate(rt, latest, pkg) {
  const a = reportedImageApps(rt?.state).find((x) => x.pkg === pkg);
  return a ? (latest?.imageApps ?? []).find((x) => x.pkg === pkg && x.signer === a.s && x.versionCode > a.c) ?? null : null;
}
