import { z } from "zod";
import type { LoginClient } from "./users";
import { loginClientSchema } from "../schemas";
import { mailboxKey } from "../domain/mailbox";

/** A user whose legacy identity carries the login's email, and whether the new issuer is linked already. */
export interface LegacyMatch {
  readonly userId: string;
  readonly linked: boolean;
}

/** A first login that waits for the user to confirm a new account (ADR-015). */
export interface PendingSignup {
  readonly issuer: string;
  readonly subject: string;
  readonly email: string;
  readonly client: LoginClient;
}

const legacyMatchRowSchema = z.object({
  user_id: z.string(),
  email: z.string(),
  linked: z.number(),
});

const pendingSignupRowSchema = z.object({
  issuer: z.string(),
  subject: z.string(),
  email: z.string(),
  client: loginClientSchema,
});

/**
 * Users with an identity of the legacy issuer and the same mailbox (`mailboxKey`: case, and for
 * Gmail dots, "+tag" and googlemail.com). The legacy issuer has a handful of identities, so they
 * are compared in code; two distinct users are enough to tell "exactly one" from "several".
 */
export async function legacyMatches(
  db: Readonly<D1Database>,
  legacyIssuer: string,
  issuer: string,
  email: string,
): Promise<LegacyMatch[]> {
  const result = await db
    .prepare(
      "SELECT DISTINCT i.user_id, i.email, EXISTS (SELECT 1 FROM auth_identities o" +
        " WHERE o.user_id = i.user_id AND o.issuer = ?2) AS linked" +
        " FROM auth_identities i WHERE i.issuer = ?1 AND i.email IS NOT NULL",
    )
    .bind(legacyIssuer, issuer)
    .all();

  const wanted = mailboxKey(email);
  const matches = new Map<string, LegacyMatch>();

  for (const raw of result.results) {
    const row = legacyMatchRowSchema.parse(raw);

    if (mailboxKey(row.email) === wanted)
      matches.set(row.user_id, { userId: row.user_id, linked: row.linked === 1 });

    if (matches.size > 1) break;
  }

  return [...matches.values()];
}

/**
 * Adds the identity to the user unless the user already has one of this issuer. The guard sits in
 * the statement, so two racing takeovers of one account link at most one subject.
 */
export async function linkIdentity(
  db: Readonly<D1Database>,
  identity: Readonly<{
    issuer: string;
    subject: string;
    userId: string;
    email: string;
    nowIso: string;
  }>,
): Promise<boolean> {
  const result = await db
    .prepare(
      "INSERT INTO auth_identities (issuer, subject, user_id, email, linked_at)" +
        " SELECT ?1, ?2, ?3, ?4, ?5 WHERE NOT EXISTS" +
        " (SELECT 1 FROM auth_identities WHERE user_id = ?3 AND issuer = ?1)",
    )
    .bind(identity.issuer, identity.subject, identity.userId, identity.email, identity.nowIso)
    .run();

  return result.meta.changes === 1;
}

/** Stores the pending login after a bounded sweep of expired rows, like login start does. */
export async function insertPendingSignup(
  db: Readonly<D1Database>,
  signup: Readonly<PendingSignup & { codeHash: string; createdAt: string; expiresAt: string }>,
): Promise<void> {
  await db.batch([
    db
      .prepare(
        "DELETE FROM pending_signups WHERE code_hash IN" +
          " (SELECT code_hash FROM pending_signups WHERE expires_at <= ?1 LIMIT 100)",
      )
      .bind(signup.createdAt),
    db
      .prepare(
        "INSERT INTO pending_signups" +
          " (code_hash, issuer, subject, email, client, created_at, expires_at)" +
          " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
      )
      .bind(
        signup.codeHash,
        signup.issuer,
        signup.subject,
        signup.email,
        signup.client,
        signup.createdAt,
        signup.expiresAt,
      ),
  ]);
}

/** Claims the pending login once; a replayed or expired code reads as unknown. */
export async function takePendingSignup(
  db: Readonly<D1Database>,
  codeHash: string,
  nowIso: string,
): Promise<PendingSignup | undefined> {
  const raw = await db
    .prepare(
      "UPDATE pending_signups SET consumed_at = ?2" +
        " WHERE code_hash = ?1 AND consumed_at IS NULL AND expires_at > ?2" +
        " RETURNING issuer, subject, email, client",
    )
    .bind(codeHash, nowIso)
    .first();

  if (raw === null) return undefined;

  return pendingSignupRowSchema.parse(raw);
}
