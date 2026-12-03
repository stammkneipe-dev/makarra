import { env } from "cloudflare:workers";
import { expect } from "vitest";
import { z } from "zod";

import { createApp } from "../src/app";
import { cookieOf } from "./auth-flow";

// Drives logins against the two extra issuers of vitest.config.ts: "access" stands for the legacy
// Cloudflare Access accounts, "ory" for Hydra (ADR-015). Each request runs the real app with the
// provider settings of one migration stage layered over the test bindings.

const BASE = "http://localhost:8787";

export const LEGACY_ISSUER = "http://127.0.0.1:8789";
export const ORY_ISSUER = "http://127.0.0.1:8790";

/** Provider settings per stage; unset keys keep the test bindings. */
export type StageVars = Readonly<Record<string, string>>;

/** Before the switch: only Access, as in production today. */
export const LEGACY_ONLY = { OIDC_PROVIDERS: "access" } satisfies StageVars;

/** During the migration: both providers, takeover on. */
export const MIGRATION = {
  OIDC_PROVIDERS: "ory,access",
  OIDC_LEGACY_LINK_ISSUER: LEGACY_ISSUER,
  OIDC_PROVIDER_ALIASES: "access=ory",
} satisfies StageVars;

/** After the switch: Ory only, takeover off, alias on. */
export const ORY_ONLY = {
  OIDC_PROVIDERS: "ory",
  OIDC_LEGACY_LINK_ISSUER: "",
  OIDC_PROVIDER_ALIASES: "access=ory",
} satisfies StageVars;

export interface OryIdentity {
  readonly subject: string;
  readonly email: string;
  readonly emailVerified?: boolean;
}

/** A request to the app with one stage's settings; `cookie` is the whole Cookie header. */
export function stageFetch(
  vars: StageVars,
  path: string,
  method = "GET",
  cookie?: string,
): Promise<Response> {
  const headers = new Headers();

  if (cookie !== undefined) headers.set("Cookie", cookie);

  const request = new Request(BASE + path, { method, headers, redirect: "manual" });

  return Promise.resolve(createApp().fetch(request, { ...env, ...vars }));
}

/**
 * Start, authorize at the test IdP, and callback. `query` goes on the start URL (client=ios),
 * `cookie` rides along on the callback (ft_oauth from /oauth/authorize).
 */
export async function stageLogin(
  vars: StageVars,
  provider: "access" | "ory",
  identity: OryIdentity,
  options: Readonly<{ query?: string; cookie?: string }> = {},
): Promise<Response> {
  const start = await stageFetch(vars, "/auth/oidc/" + provider + "/start" + (options.query ?? ""));
  expect(start.status).toBe(302);

  const authorize = new URL(start.headers.get("location") ?? "");
  authorize.searchParams.set("test_subject", identity.subject);
  authorize.searchParams.set("test_email", identity.email);
  authorize.searchParams.set("test_email_verified", String(identity.emailVerified ?? true));

  const idp = await fetch(authorize.href, { redirect: "manual" });
  const callbackUrl = idp.headers.get("location") ?? "";
  expect(callbackUrl).toContain("/auth/oidc/" + provider + "/callback");

  const state = cookieOf(start.headers.getSetCookie(), "ft_oidc");
  const cookie = options.cookie === undefined ? state : state + "; " + options.cookie;

  return stageFetch(vars, callbackUrl.slice(BASE.length), "GET", cookie);
}

/** A legacy Access account as production has it: Access sends no email_verified claim. */
export async function legacyAccount(subject: string, email: string): Promise<string> {
  const callback = await stageLogin(LEGACY_ONLY, "access", {
    subject,
    email,
    emailVerified: false,
  });

  expect(callback.headers.get("location")).toBe("/dashboard");

  return userIdOf(LEGACY_ISSUER, subject);
}

const UserIdSchema = z.object({ user_id: z.string() }).nullable();

export async function userIdOf(issuer: string, subject: string): Promise<string> {
  const row = await env.DB.prepare(
    "SELECT user_id FROM auth_identities WHERE issuer = ?1 AND subject = ?2",
  )
    .bind(issuer, subject)
    .first();

  return UserIdSchema.parse(row)?.user_id ?? "";
}

type Answer = Readonly<{ headers: Readonly<Headers> }>;

export function sessionOf(response: Answer): string {
  return cookieOf(response.headers.getSetCookie(), "ft_session");
}

export function signupOf(response: Answer): string {
  return cookieOf(response.headers.getSetCookie(), "ft_signup");
}

export function locationHeader(response: Answer): string {
  return response.headers.get("location") ?? "";
}

/** Confirms the pending signup with the ft_signup cookie of the confirmation page. */
export function confirmSignup(vars: StageVars, signupCookie: string): Promise<Response> {
  return stageFetch(vars, "/auth/signup", "POST", signupCookie);
}

/** The handoff code of a makarra://auth/finish redirect; empty for any other target. */
export function handoffCodeOf(response: Answer): string {
  const location = new URL(locationHeader(response));
  const finish = location.protocol + "//" + location.host + location.pathname;

  return finish === "makarra://auth/finish" ? (location.searchParams.get("code") ?? "") : "";
}

export function bearer(token: string) {
  return { headers: { Authorization: "Bearer " + token } };
}
