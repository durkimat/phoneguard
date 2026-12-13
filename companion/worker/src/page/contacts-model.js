// The contacts the parent keeps for a phone (hub.js checks them again): pure helpers, used by the page and by the Worker.

export const MAX_CONTACTS = 150;
export const cleanNumber = (s) => (String(s ?? "").trim().startsWith("+") ? "+" : "") + String(s ?? "").replace(/[^0-9*#]/g, "");
/** The last nine digits: what two writings of one number share (07700 900701, +447700900701). */
export const numberKey = (s) => { const d = String(s ?? "").replace(/\D/g, ""); return d.length > 9 ? d.slice(-9) : d; };

/** Names and numbers from a vCard file (.vcf): one entry per card that has both. */
export function parseVcards(text) {
  const out = [];
  let name = "", numbers = [], structured = "";
  for (const line of String(text ?? "").replace(/\r\n?/g, "\n").replace(/\n[ \t]/g, "").split("\n")) {
    const colon = line.indexOf(":"); if (colon < 0) continue;
    const key = line.slice(0, colon).split(";")[0].replace(/^item\d+\./i, "").toUpperCase(), value = line.slice(colon + 1).replace(/\\,/g, ",").replace(/\;/g, ";").trim();
    if (key === "BEGIN") { name = ""; numbers = []; structured = ""; }
    else if (key === "FN") name = value;
    else if (key === "N") structured = value.split(";").slice(0, 2).reverse().filter(Boolean).join(" ");
    else if (key === "TEL") { const n = cleanNumber(value.replace(/^tel:/i, "")); if (n && !numbers.some((x) => numberKey(x) === numberKey(n))) numbers.push(n); }
    else if (key === "END" && (name || structured) && numbers.length) out.push({ name: (name || structured).slice(0, 40), numbers: numbers.slice(0, 3) });
  }
  return out;
}

/** Those on the phone that the parent's list does not have (the child added them). */
export const addedOnPhone = (parent, onPhone) => {
  const mine = new Set((parent ?? []).flatMap((c) => c.numbers.map(numberKey)));
  return (onPhone ?? []).filter((x) => Array.isArray(x) && x[1] && !mine.has(numberKey(x[1])));
};
