// What a phone last reported, kept as JSON text in one column. It must always be readable again, so it is never cut in the middle: if it is too
// long, whole fields are left out, the longest first (a missing field only means the page says less until the next check-in).
export const STATE_LIMIT = 16000;

export function packState(state) {
  const o = { ...state };
  let text = JSON.stringify(o);
  while (text.length > STATE_LIMIT && Object.keys(o).length) {
    const longest = Object.keys(o).reduce((a, k) => (JSON.stringify(o[k] ?? null).length > JSON.stringify(o[a] ?? null).length ? k : a));
    delete o[longest];
    text = JSON.stringify(o);
  }
  return text;
}

/** Rows written before this could hold cut-off text: that reads as nothing reported. */
export function readState(text) {
  try { const o = JSON.parse(text || "{}"); return o && typeof o === "object" ? o : {}; } catch { return {}; }
}
