// Offline checks of the sign-in test script (oauth-test.mjs) with fake sign-in, token and Cloudflare servers. The real run needs the owner's Cloudflare account.
import assert from "node:assert/strict";
import crypto from "node:crypto";
import http from "node:http";
import { pkce, authorizeUrl, waitForCode, exchange, describeToken, runTest } from "../oauth-test.mjs";
import { CfError } from "../engine.mjs";
let n = 0; const ok = (m) => { n++; console.log("  ok  " + m); };

// PKCE: the challenge is the S256 of the verifier
{ const { verifier, challenge } = pkce(); assert.equal(challenge, crypto.createHash("sha256").update(verifier).digest("base64url")); assert.ok(verifier.length >= 43); ok("PKCE verifier and S256 challenge"); }

// the authorisation address carries everything Cloudflare needs
{ const u = new URL(authorizeUrl({ clientId: "abc", redirect: "http://127.0.0.1:8976/callback", scopes: "a.write offline_access", state: "st", challenge: "ch" }));
  assert.equal(u.origin + u.pathname, "https://dash.cloudflare.com/oauth2/auth");
  assert.deepEqual(Object.fromEntries(u.searchParams), { response_type: "code", client_id: "abc", redirect_uri: "http://127.0.0.1:8976/callback", scope: "a.write offline_access", state: "st", code_challenge: "ch", code_challenge_method: "S256" }); ok("authorisation address"); }

const free = () => new Promise((r) => { const s = http.createServer().listen(0, "127.0.0.1", () => { const p = s.address().port; s.close(() => r(p)); }); });
const hit = (port, qs) => fetch(`http://127.0.0.1:${port}/callback?${qs}`).then((r) => r.status);

// the local callback: right state gives the code; wrong state, an error answer and silence are refused
{ const port = await free(); const w = waitForCode({ port, state: "S1", timeoutMs: 5000 }); await new Promise((r) => setTimeout(r, 100));
  assert.equal(await hit(port, "code=C1&state=S1"), 200); assert.equal(await w, "C1"); ok("callback returns the code when the state matches"); }
{ const port = await free(); const w = waitForCode({ port, state: "S1", timeoutMs: 5000 }); w.catch(() => {}); await new Promise((r) => setTimeout(r, 100));
  assert.equal(await hit(port, "code=C1&state=OTHER"), 400); await assert.rejects(w, /state/); ok("callback refuses a wrong state"); }
{ const port = await free(); const w = waitForCode({ port, state: "S1", timeoutMs: 5000 }); w.catch(() => {}); await new Promise((r) => setTimeout(r, 100));
  assert.equal(await hit(port, "error=access_denied&state=S1"), 400); await assert.rejects(w, /access_denied/); ok("callback reports a refused sign-in"); }
{ const port = await free(); await assert.rejects(waitForCode({ port, state: "S", timeoutMs: 150 }), /5 minutes/); ok("callback gives up when no one signs in"); }

// a fake token endpoint
const calls = []; const fakeFetch = (mode = "ok") => async (url, init) => {
  const body = Object.fromEntries(new URLSearchParams(init.body)); calls.push({ url, body });
  const json = (status, j) => ({ status, json: async () => j });
  if (url.endsWith("/token") && body.grant_type === "authorization_code") return mode === "denied" ? json(400, { error: "invalid_grant", error_description: "bad code" }) : json(200, { access_token: "AT-secret", refresh_token: mode === "norefresh" ? undefined : "RT-secret", token_type: "bearer", expires_in: 3600, scope: "x offline_access" });
  if (url.endsWith("/token") && body.grant_type === "refresh_token") return json(200, { access_token: "AT2-secret", refresh_token: "RT2-secret", token_type: "bearer", expires_in: 3600 });
  if (url.endsWith("/revoke")) return json(200, {});
  return json(404, {});
};
{ const j = await exchange({ clientId: "abc", redirect: "r", code: "C", verifier: "V", fetchImpl: fakeFetch() }); assert.equal(calls[0].body.code_verifier, "V"); assert.ok(!("client_secret" in calls[0].body)); assert.deepEqual(describeToken(j), { type: "bearer", scope: "x offline_access", expires_in: 3600, refresh_token: true, id_token: false });
  assert.ok(!/(AT|RT)-secret/.test(JSON.stringify(describeToken(j)))); ok("token request uses the verifier and no client secret; the report holds no token"); }
await assert.rejects(exchange({ clientId: "abc", redirect: "r", code: "C", verifier: "V", fetchImpl: fakeFetch("denied") }), /invalid_grant bad code/); ok("a refused code is reported");

// the whole test with fake deployment steps
const mkDeps = (over = {}) => { const log = []; return { log, deps: { cf: (t) => (log.push(`cf:${t}`), () => {}), listAccounts: async () => [{ id: "A1", name: "x" }], scriptExists: async () => false, waitForCode: async () => "CODE",
  setUp: async ({ name }) => { log.push("setUp:" + name); return { host: name + ".workers.dev", adminToken: "k" }; }, updateWorker: async () => ({ from: "0.13.0", to: "0.13.0" }), deleteWorker: async (c, a, name) => log.push("delete:" + name), ...over } }; };
{ const { log, deps } = mkDeps(); const out = []; const r = await runTest({ clientId: "abc", scopes: "x offline_access", out: (l) => out.push(l), fetchImpl: fakeFetch(), deps });
  assert.ok(r.passed, JSON.stringify(r.steps)); assert.ok(log.some((l) => /^setUp:pg-oauth-test-[0-9a-f]{8}$/.test(l)) && log.some((l) => /^delete:pg-oauth-test-/.test(l)));
  const text = out.join("\n"); assert.ok(!/(AT|RT|AT2|RT2)-secret/.test(text), "no token reaches the report"); assert.ok(text.includes("ALL PASSED")); ok("full run: install, update, delete, refresh and revoke all reported, no token printed"); }
// the name is free when checked and exists after the half install
{ let asked = 0; const { log, deps } = mkDeps({ setUp: async () => { throw new CfError("/x", 403, [{ code: 10000, message: "Authentication error" }]); }, scriptExists: async () => ++asked > 1 }); const out = []; const r = await runTest({ clientId: "abc", scopes: "x", out: (l) => out.push(l), fetchImpl: fakeFetch(), deps });
  assert.ok(!r.passed); assert.match(out.join("\n"), /FAIL {2}deploy test: .*403.*Authentication error/); assert.ok(log.some((l) => l.startsWith("delete:")), "a half-installed Worker is deleted"); ok("a refused deployment is reported with Cloudflare's error and the leftover is deleted"); }
{ const { deps } = mkDeps({ listAccounts: async () => [{ id: "A1" }, { id: "A2" }] }); const out = []; const r = await runTest({ clientId: "abc", scopes: "x", out: (l) => out.push(l), fetchImpl: fakeFetch(), deps }); assert.ok(!r.passed); assert.match(out.join("\n"), /several accounts/); ok("several accounts: it asks for one and deploys nothing"); }
{ const { log, deps } = mkDeps({ scriptExists: async () => true }); await runTest({ clientId: "abc", scopes: "x", out: () => {}, fetchImpl: fakeFetch(), deps }); assert.ok(!log.some((l) => l.startsWith("setUp:")), "an existing name is never used"); assert.ok(!log.some((l) => l.startsWith("delete:")), "and never deleted"); ok("an existing Worker name is never used and never deleted"); }
{ const { deps } = mkDeps(); const out = []; const r = await runTest({ clientId: "abc", scopes: "x", out: (l) => out.push(l), fetchImpl: fakeFetch("norefresh"), deps }); assert.match(out.join("\n"), /FAIL {2}REFRESH: no refresh token/); ok("a missing refresh token is reported"); }
console.log(`\n${n} checks passed`);
