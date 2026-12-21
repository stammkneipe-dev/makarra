/** Rows deleted per table per sweep; the bound keeps one cron run cheap even after a backlog. */
const SWEEP_LIMIT = 1000;

/**
 * Deletes auth rows no read path can use any more: expired browser sessions, expired share
 * invitations, expired Talos keys, and key cache rows too old to admit a key without the gate.
 * Expired import batches go too; each holds up to one upload.
 * Revoked, unexpired key rows stay: they refuse the key at once, even while the gate is down.
 */
export async function sweepExpiredAuthRows(
  db: Readonly<D1Database>,
  cutoffs: Readonly<{ nowIso: string; keyStaleBeforeIso: string }>,
): Promise<void> {
  await db.batch([
    db
      .prepare(
        "DELETE FROM trainer_template_links WHERE id IN (SELECT id FROM trainer_template_links WHERE expires_at <= ?1 LIMIT ?2)",
      )
      .bind(cutoffs.nowIso, SWEEP_LIMIT),
    db
      .prepare(
        "DELETE FROM share_requests WHERE id IN (SELECT id FROM share_requests WHERE expires_at <= ?1 LIMIT ?2)",
      )
      .bind(cutoffs.nowIso, SWEEP_LIMIT),
    db
      .prepare(
        "DELETE FROM sessions WHERE token_hash IN" +
          " (SELECT token_hash FROM sessions WHERE expires_at <= ?1 LIMIT ?2)",
      )
      .bind(cutoffs.nowIso, SWEEP_LIMIT),
    db
      .prepare(
        "DELETE FROM share_invitations WHERE code_hash IN" +
          " (SELECT code_hash FROM share_invitations WHERE expires_at <= ?1 LIMIT ?2)",
      )
      .bind(cutoffs.nowIso, SWEEP_LIMIT),
    db
      .prepare(
        "DELETE FROM talos_key_cache WHERE key_hash IN (SELECT key_hash FROM talos_key_cache" +
          " WHERE expires_at <= ?1 OR (revoked_at IS NULL AND verified_at <= ?2) LIMIT ?3)",
      )
      .bind(cutoffs.nowIso, cutoffs.keyStaleBeforeIso, SWEEP_LIMIT),
    db
      .prepare(
        "DELETE FROM import_batches WHERE id IN (SELECT id FROM import_batches WHERE expires_at <= ?1 LIMIT ?2)",
      )
      .bind(cutoffs.nowIso, SWEEP_LIMIT),
  ]);
}
