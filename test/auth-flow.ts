import { env, exports } from "cloudflare:workers";
import { expect } from "vitest";
import { z } from "zod";

// Drives the real OIDC flow against the signing provider Worker from
// test/oidc-provider.ts: start, authorize, token exchange, callback, session
// cookie, dashboard.

const BASE = "http://localhost:8787";

export const TokenListSchema = z.object({
  tokens: z.array(
    z.object({
      id: z.string(),
      name: z.string(),
      created_at: z.string(),
      last_used_at: z.string().nullable(),
      revoked_at: z.string().nullable(),
    }),
  ),
});

export const TokenCreatedSchema = z.object({
  id: z.string(),
  name: z.string(),
  created_at: z.string(),
  last_used_at: z.string().nullable(),
  revoked_at: z.string().nullable(),
  token: z.string(),
});

export interface FlowIdentity {
  readonly subject: string;
  readonly email: string;
  readonly emailVerified?: boolean;
  readonly signingKey?: "foreign";
}

// The Worker binding follows redirects by default; the flow must see each 302 and its cookies.
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- RequestInit is the runtime's Request construction contract; no readonly mapping expresses it.
export function appFetch(url: string, init?: Readonly<RequestInit>): Promise<Response> {
  const target = url.startsWith("http") ? url : BASE + url;

  return exports.default.fetch(new Request(target, { ...init, redirect: "manual" }));
}

export function setCookieOf(cookies: readonly string[], name: string): string {
  return cookies.find((value) => value.startsWith(name + "=")) ?? "";
}

export function cookieOf(cookies: readonly string[], name: string): string {
  return setCookieOf(cookies, name).split(";")[0] ?? "";
}

export async function rowCount(sql: string, value: string): Promise<number> {
  const row = await env.DB.prepare(sql).bind(value).first();

  return z.object({ n: z.number() }).parse(row).n;
}

export async function driveLogin(identity: FlowIdentity) {
  const start = await appFetch("/auth/oidc/test/start");
  expect(start.status).toBe(302);

  // The test IdP picks the signing-in user from test_* parameters on the
  // authorize URL, the way a real IdP decides who is signing in.
  const authorize = new URL(start.headers.get("location") ?? "");
  authorize.searchParams.set("test_subject", identity.subject);
  authorize.searchParams.set("test_email", identity.email);
  authorize.searchParams.set("test_email_verified", String(identity.emailVerified ?? true));

  if (identity.signingKey !== undefined)
    authorize.searchParams.set("test_signing_key", identity.signingKey);

  const providerResponse = await fetch(authorize.href, { redirect: "manual" });
  expect(providerResponse.status).toBe(302);

  const callbackUrl = providerResponse.headers.get("location") ?? "";
  expect(callbackUrl).toContain("/auth/oidc/test/callback");

  const cookie = cookieOf(start.headers.getSetCookie(), "ft_oidc");
  const callback = await appFetch(callbackUrl, { headers: { Cookie: cookie } });

  return { callback, callbackUrl, cookie };
}

export async function driveAuthorize(): Promise<string> {
  const start = await appFetch("/auth/oidc/test/start");
  const authorize = new URL(start.headers.get("location") ?? "");
  const providerResponse = await fetch(authorize.href, { redirect: "manual" });

  return providerResponse.headers.get("location") ?? "";
}

export async function loginSessionCookie(identity: FlowIdentity): Promise<string> {
  const { callback } = await driveLogin(identity);

  return cookieOf(callback.headers.getSetCookie(), "ft_session");
}

export async function createBrowserToken(session: string, name: string): Promise<string> {
  const created = await appFetch("/tokens", {
    method: "POST",
    headers: { Cookie: session, "content-type": "application/x-www-form-urlencoded" },
    body: "name=" + encodeURIComponent(name),
  });

  expect(created.status).toBe(200);

  const page = await created.text();
  const match = page.match(/ft_[A-Za-z0-9_-]{43}/u);

  return match?.[0] ?? "";
}
