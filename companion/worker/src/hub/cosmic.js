// Cosmic SMS (https://www.cosmicsms.com/sms-api): one text through its REST API. Account username and API password, HTTP Basic.
// The pages document SUCCESS and the other status ids; the exact error body is not shown, so anything but SUCCESS is reported as it comes.

const URL_SEND = "https://api.cosmicsms.com/prod/rest/sms/send";
const esc = (s) => String(s).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;");

/** International format without + or leading 0: "+44 7700 900701" and "07700 900701" give 447700900701. UK numbers only get a 0 turned into 44. */
export function normalizeNumber(raw) {
  let d = String(raw ?? "").replace(/[\s\-().]/g, "");
  if (d.startsWith("+")) d = d.slice(1); else if (d.startsWith("00")) d = d.slice(2); else if (d.startsWith("0")) d = "44" + d.slice(1);
  return /^[1-9]\d{7,14}$/.test(d) ? d : "";
}

export const sendBody = (sender, text, number) => `<?xml version="1.0" encoding="UTF-8"?>\n<sendsms><sender>${esc(sender)}</sender><message>${esc(text)}</message><multilingual>0</multilingual><mobiles><mobile>${esc(number)}</mobile></mobiles></sendsms>`;

export function parseReply(status, text) {
  const tag = (t) => new RegExp(`<${t}>([^<]*)</${t}>`).exec(text)?.[1];
  const id = tag("statusid"), detail = tag("statustext") ?? "";
  if (status === 401) return { ok: false, detail: "Cosmic SMS did not accept the username or API password" };
  if (status === 402) return { ok: false, detail: "Cosmic SMS has no credit left" };
  if (id === "SUCCESS") return { ok: true, batch: tag("batch") ?? "", detail: "sent" };
  return { ok: false, detail: (id ? `${id}${detail ? ": " + detail : ""}` : `Cosmic SMS answered ${status}`).slice(0, 120) };
}

/** account: {user, pass, sender}. fetcher is injectable for tests. Never throws. */
export async function send(account, number, text, fetcher = fetch) {
  try {
    const r = await fetcher(URL_SEND, { method: "POST", headers: { "content-type": "application/xml", authorization: "Basic " + btoa(`${account.user}:${account.pass}`) }, body: sendBody(account.sender || "PhoneGuard", text, number) });
    return parseReply(r.status, await r.text());
  } catch (e) { return { ok: false, detail: "could not reach Cosmic SMS" }; }
}
