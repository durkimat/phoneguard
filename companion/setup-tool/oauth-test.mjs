// A one-off test: can "Sign in with Cloudflare" (self-managed OAuth, authorization code with PKCE) do everything the setup tool does with an API token?
// It signs in through a small local web server, then installs a THROWAWAY companion (a Worker with its database object, a secret and a workers.dev address)
// into the signed-in account, updates it, deletes it and revokes the sign-in. It never touches an existing Worker: the name is random and must not exist.
// Tokens stay in memory: they are never printed or saved. Run it on a computer with a browser:
//   CLIENT_ID=<the OAuth client's ID> SCOPES="<scope names separated by spaces>" node oauth-test.mjs
// Optional: PORT (default 8976), REDIRECT (default http://127.0.0.1:PORT/callback), ACCOUNT (an account ID, if there are several), OPEN=1 to try the browser.
import crypto from "node:crypto";
import http from "node:http";
import { spawn } from "node:child_process";
import { cf, listAccounts, scriptExists, deleteWorker, setUp, updateWorker, releaseBundle, CfError } from "./engine.mjs";

export const ENDPOINTS = { auth: "https://dash.cloudflare.com/oauth2/auth", token: "https://dash.cloudflare.com/oauth2/token", revoke: "https://dash.cloudflare.com/oauth2/revoke" };
const b64url = (b) => Buffer.from(b).toString("base64url");

export function pkce() { const verifier = b64url(crypto.randomBytes(48)); return { verifier, challenge: b64url(crypto.createHash("sha256").update(verifier).digest()) }; }

export function authorizeUrl({ endpoints = ENDPOINTS, clientId, redirect, scopes, state, challenge }) {
  const u = new URL(endpoints.auth);
  for (const [k, v] of Object.entries({ response_type: "code", client_id: clientId, redirect_uri: redirect, scope: scopes, state, code_challenge: challenge, code_challenge_method: "S256" })) u.searchParams.set(k, v);
  return u.toString();
}

/** Waits for the browser to come back to the local address; resolves with the code (the state must match). */
export function waitForCode({ port, path = "/callback", state, timeoutMs = 300_000, host = "127.0.0.1" }) {
  return new Promise((resolve, reject) => {
    const server = http.createServer((req, res) => {
      const u = new URL(req.url, `http://${host}:${port}`);
      if (u.pathname !== path) { res.writeHead(404).end(); return; }
      const say = (code, text) => { res.writeHead(code, { "content-type": "text/plain; charset=utf-8" }).end(text); };
      const finish = (fn, v) => { clearTimeout(timer); setTimeout(() => server.close(), 50); fn(v); };
      if (u.searchParams.get("error")) { say(400, "Sign-in was not completed. You can close this tab."); return finish(reject, new Error(`the sign-in page said: ${u.searchParams.get("error")} ${u.searchParams.get("error_description") ?? ""}`.trim())); }
      if (u.searchParams.get("state") !== state) { say(400, "Unexpected sign-in answer (wrong state). Nothing was done."); return finish(reject, new Error("the answer did not carry our state: ignored")); }
      const code = u.searchParams.get("code");
      if (!code) { say(400, "No code."); return finish(reject, new Error("no code in the answer")); }
      say(200, "Signed in. You can close this tab and go back to the terminal."); finish(resolve, code);
    });
    const timer = setTimeout(() => { server.close(); reject(new Error("no one signed in within 5 minutes")); }, timeoutMs);
    server.on("error", (e) => { clearTimeout(timer); reject(e); });
    server.listen(port, host);
  });
}

async function tokenCall(url, params, fetchImpl) {
  const r = await fetchImpl(url, { method: "POST", headers: { "content-type": "application/x-www-form-urlencoded", accept: "application/json" }, body: new URLSearchParams(params).toString() });
  const j = await r.json().catch(() => ({}));
  return { status: r.status, j };
}

export async function exchange({ endpoints = ENDPOINTS, clientId, redirect, code, verifier, fetchImpl = fetch }) {
  const { status, j } = await tokenCall(endpoints.token, { grant_type: "authorization_code", code, redirect_uri: redirect, client_id: clientId, code_verifier: verifier }, fetchImpl);
  if (status !== 200 || !j.access_token) throw new Error(`token request refused: HTTP ${status} ${j.error ?? ""} ${j.error_description ?? ""}`.trim());
  return j;
}

/** The report never contains a token or a secret: only what kind of thing came back. */
export const describeToken = (j) => ({ type: j.token_type, scope: j.scope, expires_in: j.expires_in, refresh_token: Boolean(j.refresh_token), id_token: Boolean(j.id_token) });

export async function runTest({ clientId, scopes, port = 8976, redirect, account, out = console.log, fetchImpl = fetch, endpoints = ENDPOINTS, open = false,
  // the companion code comes from the published release, so no build or local source is needed on this computer
  deps = { cf, listAccounts, scriptExists, deleteWorker, waitForCode, updateWorker,
    setUp: async (o) => setUp({ ...o, code: (await releaseBundle({ fetchImpl: o.fetchImpl })).code }) } }) {
  const steps = []; const step = (name, ok, note = "") => { steps.push({ name, ok, note }); out(`${ok ? "PASS" : "FAIL"}  ${name}${note ? ": " + note : ""}`); return ok; };
  redirect ??= `http://127.0.0.1:${port}/callback`;
  const { verifier, challenge } = pkce(), state = b64url(crypto.randomBytes(16));
  const url = authorizeUrl({ endpoints, clientId, redirect, scopes, state, challenge });
  out("\nOpen this address in a browser on this computer, sign in to Cloudflare if asked, and press Authorize:\n\n" + url + "\n");
  if (open) { try { spawn("xdg-open", [url], { stdio: "ignore", detached: true }).unref(); } catch { /* the address above is enough */ } }
  let tokens; try {
    const code = await deps.waitForCode({ port, path: new URL(redirect).pathname, state });
    step("sign in with Cloudflare: authorised and returned a code", true);
    tokens = await exchange({ endpoints, clientId, redirect, code, verifier, fetchImpl });
    step("exchange the code for tokens (PKCE, no client secret)", true, JSON.stringify(describeToken(tokens)));
  } catch (e) { step("sign in and exchange", false, e.message); return { steps, passed: false }; }

  const call = deps.cf(tokens.access_token, fetchImpl);
  let name, acct, deployed = false, mine = false; // mine: the name was free when checked, so a Worker of that name can only be ours
  try {
    const accounts = await deps.listAccounts(call);
    step("read the accounts the sign-in may use", accounts.length > 0, `${accounts.length} account(s)`);
    if (!accounts.length) throw new Error("no accounts visible to this sign-in");
    acct = account ?? (accounts.length === 1 ? accounts[0].id : null);
    if (!acct) { step("choose the account", false, "several accounts: run again with ACCOUNT=<account id>"); throw new Error("several accounts"); }
    name = "pg-oauth-test-" + crypto.randomBytes(4).toString("hex");
    if (await deps.scriptExists(call, acct, name)) throw new Error("the throwaway name already exists: nothing was done");
    mine = true; step("the throwaway name is free", true, name);

    const installed = await deps.setUp({ token: tokens.access_token, account: acct, name, progress: (s, t) => out(`      - ${t}`), fetchImpl });
    deployed = true;
    step("INSTALL: upload the Worker with its database object, a secret and a workers.dev address, and see it answer", Boolean(installed?.host), "");

    const upd = await deps.updateWorker({ token: tokens.access_token, family: { account: acct, name, host: installed.host, parentKey: installed.adminToken }, source: "release", force: true, progress: (s, t) => out(`      - ${t}`), fetchImpl });
    step("UPDATE: replace the code, keeping the database and the secret", Boolean(upd), upd?.upToDate ? "reported up to date" : `${upd?.from ?? "?"} -> ${upd?.to ?? "?"}`);
  } catch (e) { step("deploy test", false, e instanceof CfError ? `${e.message}`.slice(0, 400) : e.message); }
  finally {
    // also when the install stopped half way: a partly uploaded Worker must not be left behind
    if (mine) { try { if (deployed || await deps.scriptExists(call, acct, name)) { await deps.deleteWorker(call, acct, name); step("DELETE the throwaway Worker", true); } } catch (e) { step("DELETE the throwaway Worker", false, `${e.message}`.slice(0, 300) + ` (delete ${name} in the dashboard)`); } }
  }

  if (tokens.refresh_token) {
    try {
      const r = await tokenCall(endpoints.token, { grant_type: "refresh_token", refresh_token: tokens.refresh_token, client_id: clientId }, fetchImpl);
      step("REFRESH: a new access token from the refresh token", r.status === 200 && Boolean(r.j.access_token), r.status === 200 ? JSON.stringify(describeToken(r.j)) : `HTTP ${r.status} ${r.j.error ?? ""}`);
      if (r.status === 200 && r.j.refresh_token) tokens.refresh_token = r.j.refresh_token;
      if (r.status === 200 && r.j.access_token) tokens.access_token = r.j.access_token;
    } catch (e) { step("REFRESH", false, e.message); }
  } else step("REFRESH: no refresh token was issued", false, "add the offline_access scope to get one");

  try {
    const r = await tokenCall(endpoints.revoke, { token: tokens.refresh_token ?? tokens.access_token, client_id: clientId }, fetchImpl);
    step("REVOKE: end this sign-in", r.status === 200, `HTTP ${r.status}`);
  } catch (e) { step("REVOKE", false, e.message); }
  const passed = steps.every((s) => s.ok); out(`\n${passed ? "ALL PASSED" : "SOME STEPS FAILED"}: ${steps.filter((s) => s.ok).length} of ${steps.length}`);
  return { steps, passed };
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const clientId = process.env.CLIENT_ID, scopes = process.env.SCOPES;
  if (!clientId || !scopes) { console.error("Set CLIENT_ID and SCOPES (names separated by spaces). See the top of this file."); process.exit(2); }
  const r = await runTest({ clientId, scopes, port: Number(process.env.PORT ?? 8976), redirect: process.env.REDIRECT, account: process.env.ACCOUNT, open: process.env.OPEN === "1" });
  process.exit(r.passed ? 0 : 1);
}
