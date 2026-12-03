import { expect } from "vitest";
import { z } from "zod";

import { appFetch, cookieOf, loginSessionCookie } from "./auth-flow";

// Drives the MCP OAuth flow the way Claude or Grok Bot's connect card does: dynamic registration,
// authorize with PKCE, consent, code exchange.

export const REDIRECT_URI = "https://agent.example/callback";

export const MCP_RESOURCE = "http://localhost:8787/mcp";

const RegisteredSchema = z.object({ client_id: z.string(), client_name: z.string() });

const TokenSchema = z.object({ access_token: z.string(), token_type: z.string() });

export const VERIFIER = "verifier-" + "x".repeat(50);

async function challenge(verifier: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier));
  let binary = "";

  for (const byte of new Uint8Array(digest)) binary += String.fromCodePoint(byte);

  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

export async function registerClient(name: string): Promise<string> {
  const response = await appFetch("/oauth/register", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      client_name: name,
      redirect_uris: [REDIRECT_URI],
      token_endpoint_auth_method: "none",
    }),
  });

  expect(response.status).toBe(201);

  return RegisteredSchema.parse(await response.json()).client_id;
}

export async function authorizePath(clientId: string): Promise<string> {
  const query = new URLSearchParams({
    response_type: "code",
    client_id: clientId,
    redirect_uri: REDIRECT_URI,
    state: "client-state",
    code_challenge: await challenge(VERIFIER),
    code_challenge_method: "S256",
    resource: MCP_RESOURCE,
  });

  return "/oauth/authorize?" + query.toString();
}

export interface ConsentForm {
  readonly handle: string;
  readonly csrf: string;
  readonly cookie: string;
}

/** The consent page's hidden fields, and the session plus the page's binding cookie. */
export async function openConsent(session: string, path: string): Promise<ConsentForm> {
  const page = await appFetch(path, { headers: { Cookie: session } });

  expect(page.status).toBe(200);

  const html = await page.text();

  const binding = page.headers
    .getSetCookie()
    .find((value) => value.startsWith("__Host-oauth-consent"));

  return {
    handle: /name="handle" value="([^"]+)"/u.exec(html)?.[1] ?? "",
    csrf: /name="csrf" value="([^"]+)"/u.exec(html)?.[1] ?? "",
    cookie: session + "; " + (binding?.split(";")[0] ?? ""),
  };
}

export function submitConsent(
  form: ConsentForm,
  decision: "allow" | "deny",
  csrf = form.csrf,
): Promise<Response> {
  return appFetch("/oauth/authorize", {
    method: "POST",
    headers: { Cookie: form.cookie, "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ handle: form.handle, csrf, decision }).toString(),
  });
}

export async function exchangeCode(clientId: string, code: string): Promise<string> {
  const response = await appFetch("/oauth/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "authorization_code",
      code,
      redirect_uri: REDIRECT_URI,
      client_id: clientId,
      code_verifier: VERIFIER,
      resource: MCP_RESOURCE,
    }).toString(),
  });

  expect(response.status).toBe(200);

  return TokenSchema.parse(await response.json()).access_token;
}

/** Registration, login, consent, and code exchange: an OAuth access token for /mcp. */
export async function oauthAccessToken(subject: string): Promise<string> {
  const clientId = await registerClient("Agent " + subject);
  const session = await loginSessionCookie({ subject, email: subject + "@example.com" });
  const form = await openConsent(session, await authorizePath(clientId));
  const allowed = await submitConsent(form, "allow");

  expect(allowed.status).toBe(302);

  const code = new URL(allowed.headers.get("location") ?? "").searchParams.get("code") ?? "";

  return exchangeCode(clientId, code);
}

/** The OIDC login with an extra cookie on the callback, as a browser that came from /oauth/authorize. */
export async function loginCarrying(subject: string, extraCookie: string): Promise<Response> {
  const start = await appFetch("/auth/oidc/test/start");
  const authorize = new URL(start.headers.get("location") ?? "");

  authorize.searchParams.set("test_subject", subject);
  authorize.searchParams.set("test_email", subject + "@example.com");

  const provider = await fetch(authorize.href, { redirect: "manual" });
  const state = cookieOf(start.headers.getSetCookie(), "ft_oidc");

  return appFetch(provider.headers.get("location") ?? "", {
    headers: { Cookie: state + "; " + extraCookie },
  });
}

export function locationOf(location: string | null): URL {
  return new URL(location ?? "", "http://localhost:8787");
}

/** The grant id in the dashboard's first revoke form. */
export function grantIdOn(dashboard: string): string {
  return /action="\/oauth\/grants\/([^/]+)\/revoke"/u.exec(dashboard)?.[1] ?? "";
}
