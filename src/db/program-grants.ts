/**
 * Grants a built-in program to a user after a redeemed code (migration 0024). Idempotent: a second
 * redemption keeps the first grant. False when no built-in program has
 * this id.
 */
export async function grantBuiltinProgram(
  db: Readonly<D1Database>,
  userId: string,
  programId: string,
  nowIso: string,
): Promise<boolean> {
  const raw = await db
    .prepare("SELECT 1 AS found FROM programs WHERE id = ?1 AND user_id IS NULL")
    .bind(programId)
    .first();

  if (raw === null) return false;

  await db
    .prepare(
      "INSERT INTO program_grants (user_id, program_id, granted_at) VALUES (?1, ?2, ?3)" +
        " ON CONFLICT (user_id, program_id) DO NOTHING",
    )
    .bind(userId, programId, nowIso)
    .run();

  return true;
}
