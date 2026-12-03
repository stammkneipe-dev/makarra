import { env, exports } from "cloudflare:workers";
import { expect } from "vitest";
import { z } from "zod";
import { mintApiToken, sha256Hex } from "../src/auth";
import { insertApiToken } from "../src/db/users";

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
      kind: z.enum(["talos", "legacy"]),
      expires_at: z.string().nullable(),
    }),
  ),
});

export const TokenCreatedSchema = z.object({
  id: z.string(),
  name: z.string(),
  created_at: z.string(),
  last_used_at: z.string().nullable(),
  revoked_at: z.string().nullable(),
  kind: z.literal("talos"),
  expires_at: z.string(),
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
  const match = page.match(/stk_v1_[1-9A-HJ-NP-Za-km-z]+_[1-9A-HJ-NP-Za-km-z]+/u);

  return match?.[0] ?? "";
}

/** The Makarra user id behind a test provider subject. */
export async function userIdOf(subject: string): Promise<string> {
  const row = await env.DB.prepare("SELECT user_id FROM auth_identities WHERE subject = ?1")
    .bind(subject)
    .first();

  return z.object({ user_id: z.string() }).parse(row).user_id;
}

/**
 * An ft_ token as older dashboards minted them, stored straight in D1. New ones only come from the
 * app login handoff; these keep working without the identity gate.
 */
export async function legacyToken(subject: string, name: string): Promise<string> {
  const token = mintApiToken();

  await insertApiToken(env.DB, {
    tokenHash: await sha256Hex(token),
    userId: await userIdOf(subject),
    name,
    createdAt: new Date().toISOString(),
  });

  return token;
}
