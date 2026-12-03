import { z } from "zod";
import {
  createUserWithIdentity,
  findApiToken,
  findIdentity,
  findSession,
  insertSession,
  touchApiToken,
} from "./db/users";
import type { LoginTransaction } from "./db/users";
import type { IdentityClaims, OidcProviderConfig } from "./oidc";
import { OidcClient } from "./oidc";
import { AUTHORIZE_PATH } from "./oauth";

export const SESSION_COOKIE = "ft_session";
export const OIDC_STATE_COOKIE = "ft_oidc";

/** An MCP client's pending /oauth/authorize query, kept across the OIDC login (ADR-008). */
export const OAUTH_RETURN_COOKIE = "ft_oauth";

export const LOGIN_TRANSACTION_TTL_SECONDS = 300;

const SESSION_MAX_AGE_SECONDS = 2_592_000;
const SESSION_TTL_MS = SESSION_MAX_AGE_SECONDS * 1000;
const TOKEN_USE_THROTTLE_MS = 60_000;

const ApiTokenSchema = z.string().regex(/^ft_[A-Za-z0-9_-]{43}$/u);
const SessionCookieSchema = z.string().min(1);

export interface AuthenticatedUser {
  readonly userId: string;
}

export type IdentityResolution =
  | { readonly kind: "user"; readonly userId: string }
  | { readonly kind: "email_not_verified" };

function randomBase64Url(bytes: number): string {
  const buffer = new Uint8Array(bytes);
  crypto.getRandomValues(buffer);

  return base64Url([...buffer]);
}

function base64Url(bytes: readonly number[]): string {
  let binary = "";

  for (const byte of bytes) binary += String.fromCodePoint(byte);

  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

/** Opaque random session token; only its SHA-256 hash is ever stored. */
export function mintSessionToken(): string {
  return randomBase64Url(32);
}

export function mintApiToken(): string {
  return "ft_" + randomBase64Url(32);
}

export async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));

  return [...new Uint8Array(digest)].map((byte) => byte.toString(16).padStart(2, "0")).join("");
}

/** Hashing first hands timingSafeEqual equal-length inputs, so neither length nor content leaks. */
export async function digestEqual(a: string, b: string): Promise<boolean> {
  const left = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(a));
  const right = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(b));

  return crypto.subtle.timingSafeEqual(left, right);
}

export function isSecure(url: string): boolean {
  return new URL(url).protocol === "https:";
}

export function readCookie(cookieHeader: string | null, name: string): string | undefined {
  if (cookieHeader === null) return undefined;

  for (const part of cookieHeader.split(";")) {
    const trimmed = part.trim();
    const separator = trimmed.indexOf("=");

    if (separator > 0 && trimmed.slice(0, separator) === name) return trimmed.slice(separator + 1);
  }

  return undefined;
}

export function sessionCookie(token: string, secure: boolean): string {
  return (
    SESSION_COOKIE +
    "=" +
    token +
    "; Path=/; HttpOnly; SameSite=Lax; Max-Age=" +
    SESSION_MAX_AGE_SECONDS +
    (secure ? "; Secure" : "")
  );
}

export function clearedSessionCookie(secure: boolean): string {
  return (
    SESSION_COOKIE + "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0" + (secure ? "; Secure" : "")
  );
}

export function oidcStateCookie(state: string, secure: boolean): string {
  return (
    OIDC_STATE_COOKIE +
    "=" +
    state +
    "; Path=/; HttpOnly; SameSite=Lax; Max-Age=" +
    LOGIN_TRANSACTION_TTL_SECONDS +
    (secure ? "; Secure" : "")
  );
}

export function clearedOidcStateCookie(secure: boolean): string {
  return (
    OIDC_STATE_COOKIE + "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0" + (secure ? "; Secure" : "")
  );
}

export function oauthReturnCookie(query: string, secure: boolean): string {
  return (
    OAUTH_RETURN_COOKIE +
    "=" +
    encodeURIComponent(query) +
    "; Path=/; HttpOnly; SameSite=Lax; Max-Age=600" +
    (secure ? "; Secure" : "")
  );
}

export function clearedOauthReturnCookie(secure: boolean): string {
  return (
    OAUTH_RETURN_COOKIE +
    "=; Path=/; HttpOnly; SameSite=Lax; Max-Age=0" +
    (secure ? "; Secure" : "")
  );
}

/**
 * Where a web login resumes an MCP authorization. The target is always /oauth/authorize on this
 * origin; the cookie only supplies the query, re-encoded, which the authorize page validates again.
 */
export function oauthReturnPath(cookieHeader: string | null): string | undefined {
  const raw = readCookie(cookieHeader, OAUTH_RETURN_COOKIE);

  if (raw === undefined || raw === "") return undefined;

  try {
    return AUTHORIZE_PATH + "?" + new URLSearchParams(decodeURIComponent(raw)).toString();
  } catch {
    return undefined;
  }
}

async function readSession(
  db: Readonly<D1Database>,
  cookieToken: string | undefined,
): Promise<AuthenticatedUser | undefined> {
  const parsed = SessionCookieSchema.safeParse(cookieToken);

  if (!parsed.success) return undefined;

  const row = await findSession(db, await sha256Hex(parsed.data));

  if (row === undefined || row.expiresAt <= new Date().toISOString()) return undefined;

  return { userId: row.userId };
}

/** The login is browser-bound: the ft_oidc cookie must carry the callback state. */
export async function stateBoundToBrowser(
  cookieHeader: string | null,
  state: string,
): Promise<boolean> {
  const bound = readCookie(cookieHeader, OIDC_STATE_COOKIE);

  return bound !== undefined && (await digestEqual(bound, state));
}

/** Resolves the ft_session cookie header to its user; the value is never stored. */
export function sessionUser(
  db: Readonly<D1Database>,
  cookieHeader: string | null,
): Promise<AuthenticatedUser | undefined> {
  return readSession(db, readCookie(cookieHeader, SESSION_COOKIE));
}

/**
 * Identity is (issuer, subject) only; email equality never links accounts. A
 * known identity logs in as is; the verified-email gate guards account creation.
 */
export async function resolveUserIdentity(
  db: Readonly<D1Database>,
  identity: IdentityClaims,
  requireEmailVerified: boolean,
  nowIso: string,
): Promise<IdentityResolution> {
  const known = await findIdentity(db, identity.iss, identity.sub);

  if (known !== undefined) return { kind: "user", userId: known.userId };

  if (requireEmailVerified && identity.email_verified !== true) {
    // Names the failed check, never the address: without it a refused first login leaves empty logs.
    console.warn("oidc login refused: email_verified is not true");

    return { kind: "email_not_verified" };
  }

  const userId = crypto.randomUUID();
  await createUserWithIdentity(db, {
    userId,
    email: identity.email,
    issuer: identity.iss,
    subject: identity.sub,
    displayName: (identity.email.split("@")[0] ?? identity.email).slice(0, 80),
    nowIso,
  });

  return { kind: "user", userId };
}

export async function issueSession(
  db: Readonly<D1Database>,
  userId: string,
  nowIso: string,
): Promise<string> {
  const token = mintSessionToken();
  await insertSession(db, {
    tokenHash: await sha256Hex(token),
    userId,
    createdAt: nowIso,
    expiresAt: new Date(Date.now() + SESSION_TTL_MS).toISOString(),
  });

  return token;
}

/** Returns null when the code exchange or the ID token verification fails. */
export async function loginIdentity(
  url: string,
  provider: OidcProviderConfig,
  state: string,
  transaction: LoginTransaction,
): Promise<IdentityClaims | null> {
  try {
    return await new OidcClient(provider).identity(url, {
      state,
      nonce: transaction.nonce,
      verifier: transaction.codeVerifier,
    });
  } catch {
    return null;
  }
}

const NO_USER: AuthenticatedUser | undefined = undefined;

/** Resolves an `Authorization: Bearer ft_…` header to its user; see {@link apiTokenUser}. */
export function bearerUser(
  db: Readonly<D1Database>,
  authorization: string | undefined,
): Promise<AuthenticatedUser | undefined> {
  if (authorization === undefined || !authorization.startsWith("Bearer "))
    return Promise.resolve(NO_USER);

  return apiTokenUser(db, authorization.slice("Bearer ".length));
}

/**
 * Resolves an API token to its user. A revoked token and an unknown token get
 * the same answer; last_used_at moves at most once a minute per token.
 */
export async function apiTokenUser(
  db: Readonly<D1Database>,
  token: string,
): Promise<AuthenticatedUser | undefined> {
  const parsed = ApiTokenSchema.safeParse(token);

  if (!parsed.success) return undefined;

  const row = await findApiToken(db, await sha256Hex(parsed.data));

  if (row === undefined || row.revokedAt !== null) return undefined;

  if (row.lastUsedAt === null || Date.now() - Date.parse(row.lastUsedAt) >= TOKEN_USE_THROTTLE_MS) {
    await touchApiToken(db, row.tokenHash, new Date().toISOString());
  }

  return { userId: row.userId };
}
