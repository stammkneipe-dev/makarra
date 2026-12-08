import { z } from "zod";
import { appClientSchema } from "../schemas";
import type { AppClient } from "./users";

const handoffRowSchema = z.object({ user_id: z.string(), client: appClientSchema });

/** A claimed handoff code: whose it is and which app started the login. */
export interface Handoff {
  readonly userId: string;
  readonly client: AppClient;
}

/** One-time code from an app login callback; only its SHA-256 hash is stored. */
export async function insertHandoff(
  db: Readonly<D1Database>,
  handoff: Readonly<{
    codeHash: string;
    userId: string;
    client: AppClient;
    createdAt: string;
    expiresAt: string;
  }>,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO login_handoffs (code_hash, user_id, client, created_at, expires_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5)",
    )
    .bind(handoff.codeHash, handoff.userId, handoff.client, handoff.createdAt, handoff.expiresAt)
    .run();
}

/**
 * Claims the code once. The conditional update makes it single-use: a replayed or expired code
 * changes no row and reads as unknown.
 */
export async function takeHandoff(
  db: Readonly<D1Database>,
  codeHash: string,
  nowIso: string,
): Promise<Handoff | undefined> {
  const claimed = await db
    .prepare(
      "UPDATE login_handoffs SET consumed_at = ?2" +
        " WHERE code_hash = ?1 AND consumed_at IS NULL AND expires_at > ?2",
    )
    .bind(codeHash, nowIso)
    .run();

  if (claimed.meta.changes !== 1) return undefined;

  const raw = await db
    .prepare("SELECT user_id, client FROM login_handoffs WHERE code_hash = ?1")
    .bind(codeHash)
    .first();

  if (raw === null) return undefined;

  const row = handoffRowSchema.parse(raw);

  return { userId: row.user_id, client: row.client };
}

/** Deletes at most 100 expired codes; the bounded sweep keeps the callback cheap. */
export async function deleteExpiredHandoffs(
  db: Readonly<D1Database>,
  nowIso: string,
): Promise<void> {
  await db
    .prepare(
      "DELETE FROM login_handoffs WHERE code_hash IN" +
        " (SELECT code_hash FROM login_handoffs WHERE expires_at <= ?1 LIMIT 100)",
    )
    .bind(nowIso)
    .run();
}

/** The app token of one device login. Coach-agent tokens are minted with source 'manual'. */
export async function insertAppToken(
  db: Readonly<D1Database>,
  token: Readonly<{ tokenHash: string; userId: string; name: string; createdAt: string }>,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO api_tokens (token_hash, user_id, name, created_at, source) VALUES (?1, ?2, ?3, ?4, 'app')",
    )
    .bind(token.tokenHash, token.userId, token.name, token.createdAt)
    .run();
}
