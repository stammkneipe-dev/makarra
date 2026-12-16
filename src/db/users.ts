import type { z } from "zod";
import {
  apiTokenRowSchema,
  identityRowSchema,
  loginTransactionRowSchema,
  sessionRowSchema,
} from "../schemas";

export interface LoginTransaction {
  readonly providerId: string;
  readonly nonce: string;
  readonly codeVerifier: string;
  readonly client: LoginClient;
}

/** Who started the login: the browser gets a session cookie, the iOS and Android apps a handoff code. */
export type LoginClient = "web" | AppClient;

/** The app behind a handoff code: iOS exchanges it for an `ft_` token, Android for an `stk_v1_` key. */
export type AppClient = "ios" | "android";

export interface IdentityRow {
  readonly userId: string;
  readonly email: string | null;
}

export interface SessionRow {
  readonly tokenHash: string;
  readonly userId: string;
  readonly expiresAt: string;
}

export interface ApiTokenRow {
  readonly tokenHash: string;
  readonly userId: string;
  readonly name: string;
  readonly createdAt: string;
  readonly lastUsedAt: string | null;
  readonly revokedAt: string | null;
}

const API_TOKEN_SELECT =
  "SELECT token_hash, user_id, name, created_at, last_used_at, revoked_at FROM api_tokens";

function toApiTokenRow(row: z.infer<typeof apiTokenRowSchema>): ApiTokenRow {
  return {
    tokenHash: row.token_hash,
    userId: row.user_id,
    name: row.name,
    createdAt: row.created_at,
    lastUsedAt: row.last_used_at,
    revokedAt: row.revoked_at,
  };
}

/** Deletes at most 100 expired rows; the bounded sweep keeps login start cheap. */
export async function deleteExpiredLoginTransactions(
  db: Readonly<D1Database>,
  nowIso: string,
): Promise<void> {
  await db
    .prepare(
      "DELETE FROM login_transactions WHERE state IN" +
        " (SELECT state FROM login_transactions WHERE expires_at <= ?1 LIMIT 100)",
    )
    .bind(nowIso)
    .run();
}

export async function insertLoginTransaction(
  db: Readonly<D1Database>,
  transaction: Readonly<{
    state: string;
    providerId: string;
    nonce: string;
    codeVerifier: string;
    client: LoginClient;
    createdAt: string;
    expiresAt: string;
  }>,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO login_transactions" +
        " (state, provider_id, nonce, code_verifier, client, created_at, expires_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
    )
    .bind(
      transaction.state,
      transaction.providerId,
      transaction.nonce,
      transaction.codeVerifier,
      transaction.client,
      transaction.createdAt,
      transaction.expiresAt,
    )
    .run();
}

/**
 * Claims the one-time login transaction. The conditional update makes the
 * transaction single-use: only the first callback with an unconsumed,
 * unexpired state wins.
 */
export async function takeLoginTransaction(
  db: Readonly<D1Database>,
  state: string,
  nowIso: string,
): Promise<LoginTransaction | undefined> {
  const claimed = await db
    .prepare(
      "UPDATE login_transactions SET consumed_at = ?2" +
        " WHERE state = ?1 AND consumed_at IS NULL AND expires_at > ?2",
    )
    .bind(state, nowIso)
    .run();

  if (claimed.meta.changes !== 1) return undefined;

  const raw = await db
    .prepare(
      "SELECT provider_id, nonce, code_verifier, client FROM login_transactions WHERE state = ?1",
    )
    .bind(state)
    .first();

  if (raw === null) return undefined;

  const row = loginTransactionRowSchema.parse(raw);

  return {
    providerId: row.provider_id,
    nonce: row.nonce,
    codeVerifier: row.code_verifier,
    client: row.client,
  };
}

export async function findIdentity(
  db: Readonly<D1Database>,
  issuer: string,
  subject: string,
): Promise<IdentityRow | undefined> {
  const raw = await db
    .prepare("SELECT user_id, email FROM auth_identities WHERE issuer = ?1 AND subject = ?2")
    .bind(issuer, subject)
    .first();

  if (raw === null) return undefined;

  const row = identityRowSchema.parse(raw);

  return { userId: row.user_id, email: row.email };
}

export async function createUserWithIdentity(
  db: Readonly<D1Database>,
  account: Readonly<{
    userId: string;
    email: string;
    issuer: string;
    subject: string;
    displayName: string;
    nowIso: string;
  }>,
): Promise<void> {
  await db.batch([
    db
      .prepare("INSERT INTO users (id, email, created_at) VALUES (?1, ?2, ?3)")
      .bind(account.userId, account.email, account.nowIso),
    db
      .prepare(
        "INSERT INTO auth_identities (issuer, subject, user_id, email, linked_at)" +
          " VALUES (?1, ?2, ?3, ?4, ?5)",
      )
      .bind(account.issuer, account.subject, account.userId, account.email, account.nowIso),
    db
      .prepare(
        "INSERT INTO profiles (user_id, display_name, weekly_strength_target, updated_at)" +
          " VALUES (?1, ?2, 2, ?3)",
      )
      .bind(account.userId, account.displayName, account.nowIso),
  ]);
}

export async function insertSession(
  db: Readonly<D1Database>,
  session: Readonly<{
    tokenHash: string;
    userId: string;
    createdAt: string;
    expiresAt: string;
  }>,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO sessions (token_hash, user_id, created_at, expires_at) VALUES (?1, ?2, ?3, ?4)",
    )
    .bind(session.tokenHash, session.userId, session.createdAt, session.expiresAt)
    .run();
}

export async function findSession(
  db: Readonly<D1Database>,
  tokenHash: string,
): Promise<SessionRow | undefined> {
  const raw = await db
    .prepare("SELECT token_hash, user_id, expires_at FROM sessions WHERE token_hash = ?1")
    .bind(tokenHash)
    .first();

  if (raw === null) return undefined;

  const row = sessionRowSchema.parse(raw);

  return { tokenHash: row.token_hash, userId: row.user_id, expiresAt: row.expires_at };
}

export async function deleteSession(db: Readonly<D1Database>, tokenHash: string): Promise<void> {
  await db.prepare("DELETE FROM sessions WHERE token_hash = ?1").bind(tokenHash).run();
}

export async function insertApiToken(
  db: Readonly<D1Database>,
  token: Readonly<{
    tokenHash: string;
    userId: string;
    name: string;
    createdAt: string;
  }>,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO api_tokens (token_hash, user_id, name, created_at) VALUES (?1, ?2, ?3, ?4)",
    )
    .bind(token.tokenHash, token.userId, token.name, token.createdAt)
    .run();
}

export async function listApiTokens(
  db: Readonly<D1Database>,
  userId: string,
): Promise<ApiTokenRow[]> {
  const result = await db
    .prepare(API_TOKEN_SELECT + " WHERE user_id = ?1 ORDER BY created_at DESC, token_hash")
    .bind(userId)
    .all();

  const rows: ApiTokenRow[] = [];

  for (const raw of result.results) {
    rows.push(toApiTokenRow(apiTokenRowSchema.parse(raw)));
  }

  return rows;
}

/** With a userId, the lookup stays inside that user's rows; without one, it serves bearer auth. */
export async function findApiToken(
  db: Readonly<D1Database>,
  tokenHash: string,
  userId?: string,
): Promise<ApiTokenRow | undefined> {
  const raw =
    userId === undefined
      ? await db
          .prepare(API_TOKEN_SELECT + " WHERE token_hash = ?1")
          .bind(tokenHash)
          .first()
      : await db
          .prepare(API_TOKEN_SELECT + " WHERE token_hash = ?1 AND user_id = ?2")
          .bind(tokenHash, userId)
          .first();

  if (raw === null) return undefined;

  return toApiTokenRow(apiTokenRowSchema.parse(raw));
}

export async function touchApiToken(
  db: Readonly<D1Database>,
  tokenHash: string,
  nowIso: string,
): Promise<void> {
  await db
    .prepare("UPDATE api_tokens SET last_used_at = ?2 WHERE token_hash = ?1")
    .bind(tokenHash, nowIso)
    .run();
}

export async function revokeApiToken(
  db: Readonly<D1Database>,
  tokenHash: string,
  nowIso: string,
): Promise<void> {
  await db
    .prepare("UPDATE api_tokens SET revoked_at = ?2 WHERE token_hash = ?1 AND revoked_at IS NULL")
    .bind(tokenHash, nowIso)
    .run();
}
