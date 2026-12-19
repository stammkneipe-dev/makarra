import { z } from "zod";
import { IMPORT_SOURCES } from "../domain/import/types";
import type { ImportSource } from "../domain/import/types";

/** One uploaded file between the review step and the commit (ADR-034); payload is the CSV text. */
export interface ImportBatch {
  readonly id: string;
  readonly userId: string;
  readonly source: ImportSource;
  readonly filename: string | null;
  readonly payload: string;
  readonly createdAt: string;
  readonly expiresAt: string;
}

const importBatchRowSchema = z.object({
  id: z.string(),
  user_id: z.string(),
  source: z.enum(IMPORT_SOURCES),
  filename: z.string().nullable(),
  payload: z.string(),
  created_at: z.string(),
  expires_at: z.string(),
});

export type ImportBatchRow = z.infer<typeof importBatchRowSchema>;

export async function insertImportBatch(
  db: Readonly<D1Database>,
  batch: Readonly<ImportBatch>,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO import_batches (id, user_id, source, filename, payload, created_at, expires_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
    )
    .bind(
      batch.id,
      batch.userId,
      batch.source,
      batch.filename,
      batch.payload,
      batch.createdAt,
      batch.expiresAt,
    )
    .run();
}

/** The batch only for its user and only before it expires; an expired or foreign id is no batch. */
export async function findImportBatch(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  nowIso: string,
): Promise<ImportBatchRow | undefined> {
  const raw = await db
    .prepare("SELECT * FROM import_batches WHERE id = ?1 AND user_id = ?2 AND expires_at > ?3")
    .bind(id, userId, nowIso)
    .first();

  return raw === null ? undefined : importBatchRowSchema.parse(raw);
}

export async function deleteImportBatch(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<void> {
  await db
    .prepare("DELETE FROM import_batches WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .run();
}

/** Every batch of this user, open or expired; a new upload replaces them, one open batch per user. */
export async function deleteUserImportBatches(
  db: Readonly<D1Database>,
  userId: string,
): Promise<void> {
  await db.prepare("DELETE FROM import_batches WHERE user_id = ?1").bind(userId).run();
}

/** Which of these workout identities this user already imported from this source. */
export async function existingDedupeKeys(
  db: Readonly<D1Database>,
  userId: string,
  source: ImportSource,
  keys: readonly string[],
): Promise<ReadonlySet<string>> {
  if (keys.length === 0) return new Set();

  const result = await db
    .prepare(
      "SELECT dedupe_key FROM imported_workouts WHERE user_id = ?1 AND source = ?2" +
        " AND dedupe_key IN (SELECT value FROM json_each(?3))",
    )
    .bind(userId, source, JSON.stringify(keys))
    .all();

  const found = new Set<string>();

  for (const raw of result.results)
    found.add(z.object({ dedupe_key: z.string() }).parse(raw).dedupe_key);

  return found;
}

export interface ImportedWorkoutRow {
  readonly userId: string;
  readonly source: ImportSource;
  readonly dedupeKey: string;
  readonly sessionId: string;
  readonly importedAt: string;
}

/** The idempotency row, appended to the session's own batch so both land or neither does. */
export function importedWorkoutStatement(
  db: Readonly<D1Database>,
  row: Readonly<ImportedWorkoutRow>,
): D1PreparedStatement {
  return db
    .prepare(
      "INSERT INTO imported_workouts (user_id, source, dedupe_key, session_id, imported_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5)",
    )
    .bind(row.userId, row.source, row.dedupeKey, row.sessionId, row.importedAt);
}
