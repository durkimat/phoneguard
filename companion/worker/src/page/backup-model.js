// Words for the Backup page (tested in test/backup.test.mjs).

/** "12 contacts, 340 texts, 25 calls". */
export function holds(info) {
  const words = { contacts: "contact", texts: "text", calls: "call", events: "calendar event", alarms: "alarm" };
  return Object.entries(words).filter(([k]) => info?.[k] > 0).map(([k, w]) => `${info[k]} ${w}${info[k] === 1 ? "" : "s"}`).join(", ") || "settings only";
}
