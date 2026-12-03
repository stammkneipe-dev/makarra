import { z } from "zod";

/** A verified Talos key as D1 caches it; the key itself is never stored, only its SHA-256. */
export interface CachedTalosKey {
  readonly keyHash: string;
  readonly userId: string;
  readonly talosKeyId: string;
  readonly expiresAt: string | null;
  readonly verifiedAt: string;
  readonly revokedAt: string | null;
}

const cachedTalosKeyRowSchema = z.object({
  key_hash: z.string(),
  user_id: z.string(),
  talos_key_id: z.string(),
  expires_at: z.string().nullable(),
  verified_at: z.string(),
  revoked_at: z.string().nullable(),
});

export async function findCachedTalosKey(
  db: Readonly<D1Database>,
  keyHash: string,
): Promise<CachedTalosKey | undefined> {
  const raw = await db
    .prepare(
      "SELECT key_hash, user_id, talos_key_id, expires_at, verified_at, revoked_at" +
        " FROM talos_key_cache WHERE key_hash = ?1",
    )
    .bind(keyHash)
    .first();

  if (raw === null) return undefined;

  const row = cachedTalosKeyRowSchema.parse(raw);

  return {
    keyHash: row.key_hash,
    userId: row.user_id,
    talosKeyId: row.talos_key_id,
    expiresAt: row.expires_at,
    verifiedAt: row.verified_at,
    revokedAt: row.revoked_at,
  };
}

/**
 * Records a fresh verification. Returns false when the key's user no longer exists in D1, so a key
 * that outlived its account is refused. A row revoked through Makarra stays revoked.
 */
export async function cacheVerifiedTalosKey(
  db: Readonly<D1Database>,
  key: Readonly<Omit<CachedTalosKey, "revokedAt">>,
): Promise<boolean> {
  const result = await db
    .prepare(
      "INSERT INTO talos_key_cache (key_hash, user_id, talos_key_id, expires_at, verified_at)" +
        " SELECT ?1, ?2, ?3, ?4, ?5 WHERE EXISTS (SELECT 1 FROM users WHERE id = ?2)" +
        " ON CONFLICT (key_hash) DO UPDATE SET user_id = excluded.user_id," +
        " talos_key_id = excluded.talos_key_id, expires_at = excluded.expires_at," +
        " verified_at = excluded.verified_at",
    )
    .bind(key.keyHash, key.userId, key.talosKeyId, key.expiresAt, key.verifiedAt)
    .run();

  return result.meta.changes === 1;
}

export async function forgetTalosKey(db: Readonly<D1Database>, keyHash: string): Promise<void> {
  await db.prepare("DELETE FROM talos_key_cache WHERE key_hash = ?1").bind(keyHash).run();
}

/** Takes effect at once: the hot path refuses the key without asking the gate again. */
export async function markTalosKeyRevoked(
  db: Readonly<D1Database>,
  talosKeyId: string,
  nowIso: string,
): Promise<void> {
  await db
    .prepare(
      "UPDATE talos_key_cache SET revoked_at = ?2 WHERE talos_key_id = ?1 AND revoked_at IS NULL",
    )
    .bind(talosKeyId, nowIso)
    .run();
}
