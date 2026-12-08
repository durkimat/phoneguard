// The Apps page of one phone: the rows, the groups shown under a mode filter, and the values each app page saves.
// Pure (no DOM, no network), so it is tested (test/apps-model.test.mjs). The server keeps every list as a sorted, de-duplicated array.

/** The avatar letter for an app (its first character, upper case). */
export const letterOf = (label) => ([...String(label ?? "").trim()][0] ?? "?").toUpperCase();

/**
 * One row per app: the name, the avatar letter, whether it came from the app store (the overnight updater's list, or Aurora itself),
 * and one entry per mode saying whether it is allowed there. Sorted by name. Package names are kept for the app page, not shown in the list.
 * [allowed(mode, pkg)] says whether a mode allows an app; [modes] is [{ id, name }].
 */
export function appRows({ apps = [], modes = [], allowed = () => false, storePkgs = new Set() } = {}) {
  return [...apps]
    .map((a) => ({
      pkg: a.pkg, label: a.label || a.pkg, letter: letterOf(a.label || a.pkg), store: storePkgs.has(a.pkg),
      modes: modes.map((m) => ({ id: m.id, name: m.name, on: Boolean(allowed(m.id, a.pkg)) })),
    }))
    .sort((x, y) => x.label.localeCompare(y.label));
}

/**
 * The list under the filter chips. "all" is one group. A mode chip gives two groups: the apps allowed in that mode first, then the rest,
 * so "Allow all" and "Block all" for that mode sit next to what they will change. Empty groups are left out.
 */
export function appGroups(rows, filter = "all", modes = []) {
  if (filter === "all" || !modes.some((m) => m.id === filter)) return rows.length ? [{ title: null, rows }] : [];
  const name = modes.find((m) => m.id === filter).name;
  const on = rows.filter((r) => r.modes.find((m) => m.id === filter)?.on), off = rows.filter((r) => !r.modes.find((m) => m.id === filter)?.on);
  return [
    { title: `Allowed in ${name} (${on.length})`, rows: on },
    { title: `Not allowed in ${name} (${off.length})`, rows: off },
  ].filter((g) => g.rows.length);
}

/** The apps that get a "from the app store" note: the ones the overnight updater lists (it updates only what the store installed). */
export function storePackages(updApps = [], auroraInstalled = false) {
  const s = new Set((updApps ?? []).map((a) => a?.pkg).filter(Boolean));
  if (auroraInstalled) s.add("com.aurora.store");
  return s;
}

/** A list setting (pinned, notes_hide, keep_running) with one app switched on or off. [list] must be fresh from the server. */
export function toggleList(list, pkg, on) {
  const s = new Set(Array.isArray(list) ? list : []);
  on ? s.add(pkg) : s.delete(pkg);
  return [...s].filter((x) => typeof x === "string" && x).sort();
}

/** The overnight settings as the phone holds them; a missing setting takes the phone's default (on, Wi-Fi only, 03:00, 60 minutes). */
export function overnightSettings(au) {
  return { on: au?.on !== false, data: au?.data === true, at: au?.at ?? "03:00", len: au?.len ?? 60, exclude: [...(au?.exclude ?? [])] };
}

/** Whether the overnight updater handles this app (only apps the store installed are in its list). */
export const overnightHandles = (updApps, pkg) => (updApps ?? []).some((a) => a?.pkg === pkg);

/** The whole auto_update object with one app's "Update it overnight" switch changed; every other value is kept as it was. */
export function overnightWith(au, pkg, updateIt) {
  const cur = overnightSettings(au);
  const exclude = updateIt ? cur.exclude.filter((x) => x !== pkg) : [...new Set([...cur.exclude, pkg])];
  return { ...cur, exclude: exclude.sort() };
}

/** Apps the phone reports that are waiting for a decision (never seen before, not yet allowed or hidden). */
export const pendingOf = (view) => (view?.pending_apps ?? []);
