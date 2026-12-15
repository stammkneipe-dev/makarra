import { listExerciseRows } from "../db/exercises";
import {
  deleteExpiredImportBatches,
  deleteImportBatch,
  existingDedupeKeys,
  findImportBatch,
  insertImportBatch,
} from "../db/imports";
import type { ImportBatchRow } from "../db/imports";
import { catalogIndex, catalogNames } from "../domain/import/catalog";
import type { CatalogEntry, CatalogIndex } from "../domain/import/catalog";
import { planImport, summarizeImport } from "../domain/import/plan";
import type { ImportSummary, NameMapping } from "../domain/import/plan";
import { parseWorkoutExport } from "../domain/import/parse";
import type { ImportSource, ParsedImport } from "../domain/import/types";
import type { ExerciseListRow } from "../exercise-types";
import { keysOf, writePlan } from "./workout-import-writes";

/** One CSV between review and commit must fit here; the worker's body limit is larger. */
export const IMPORT_MAX_BYTES = 1024 * 1024;

const BATCH_TTL_MS = 60 * 60 * 1000;

export interface ImportUpload {
  readonly source: ImportSource | undefined;
  readonly filename: string | null;
  readonly text: string;
}

/** The review step: what the file holds, what is already imported, and what a mapping may fix. */
export interface ImportReview {
  readonly batchId: string;
  readonly source: ImportSource;
  readonly summary: ImportSummary;
  readonly alreadyImported: number;
  readonly newWorkouts: number;
  readonly names: readonly string[];
}

export type PreviewOutcome =
  | { readonly ok: true; readonly review: ImportReview }
  | { readonly ok: false; readonly message: string };

export interface ImportCounts {
  readonly imported: number;
  /** Workouts the file holds that an earlier import already stored. */
  readonly skipped: number;
  readonly sets: number;
  readonly skippedSets: number;
  readonly skippedNames: readonly string[];
}

export type CommitOutcome =
  | { readonly ok: true; readonly counts: ImportCounts }
  | { readonly ok: false; readonly reason: "expired" }
  | {
      readonly ok: false;
      readonly reason: "unknown";
      readonly names: readonly string[];
      readonly review: ImportReview;
    };

function entryOf(row: Readonly<ExerciseListRow>): CatalogEntry {
  return {
    id: row.id,
    userId: row.user_id,
    name: row.name,
    nameDe: row.name_de,
    kind: row.kind,
    measure: row.measure,
  };
}

/** The catalog and the user's own exercises as the mapping sees them. */
async function indexFor(db: Readonly<D1Database>, userId: string): Promise<CatalogIndex> {
  const rows = await listExerciseRows(db, userId, "active");

  return catalogIndex(rows.map((row) => entryOf(row)));
}

async function importedCount(
  db: Readonly<D1Database>,
  userId: string,
  source: ImportSource,
  keys: readonly string[],
): Promise<number> {
  const existing = await existingDedupeKeys(db, userId, source, keys);

  return keys.filter((key) => existing.has(key)).length;
}

function reviewOf(
  batchId: string,
  file: Readonly<ParsedImport>,
  index: Readonly<CatalogIndex>,
  alreadyImported: number,
): ImportReview {
  return {
    batchId,
    source: file.source,
    summary: summarizeImport(file, index),
    alreadyImported,
    newWorkouts: file.workouts.length - alreadyImported,
    names: catalogNames(index),
  };
}

async function reviewOfBatch(
  db: Readonly<D1Database>,
  userId: string,
  batch: Readonly<ImportBatchRow>,
  file: Readonly<ParsedImport>,
  index: Readonly<CatalogIndex>,
): Promise<ImportReview> {
  const keys = await keysOf(file.source, file.workouts);
  const alreadyImported = await importedCount(db, userId, file.source, keys);

  return reviewOf(batch.id, file, index, alreadyImported);
}

/**
 * Parses the upload, stores it as a batch for the review step, and reports what it holds. Nothing
 * of the training data is written yet, and no third-party service is called.
 */
export async function previewImport(
  db: Readonly<D1Database>,
  userId: string,
  upload: Readonly<ImportUpload>,
  nowIso: string,
): Promise<PreviewOutcome> {
  const parsed = parseWorkoutExport(upload.text, upload.source);

  if (!parsed.ok) return { ok: false, message: parsed.message };

  const index = await indexFor(db, userId);
  const keys = await keysOf(parsed.file.source, parsed.file.workouts);
  const alreadyImported = await importedCount(db, userId, parsed.file.source, keys);
  const batchId = crypto.randomUUID();

  await deleteExpiredImportBatches(db, userId, nowIso);
  await insertImportBatch(db, {
    id: batchId,
    userId,
    source: parsed.file.source,
    filename: upload.filename,
    payload: upload.text,
    createdAt: nowIso,
    expiresAt: new Date(Date.parse(nowIso) + BATCH_TTL_MS).toISOString(),
  });

  return { ok: true, review: reviewOf(batchId, parsed.file, index, alreadyImported) };
}

/**
 * Writes the chosen workouts and deletes the batch. An empty mapping choice skips that exercise;
 * a chosen name the catalog does not know comes back with the review to ask again.
 */
export async function commitImport(
  db: Readonly<D1Database>,
  userId: string,
  batchId: string,
  mapping: NameMapping,
  nowIso: string,
): Promise<CommitOutcome> {
  const batch = await findImportBatch(db, batchId, userId, nowIso);

  if (batch === undefined) return { ok: false, reason: "expired" };

  const parsed = parseWorkoutExport(batch.payload, batch.source);

  if (!parsed.ok) {
    await deleteImportBatch(db, batchId, userId);

    return { ok: false, reason: "expired" };
  }

  const index = await indexFor(db, userId);
  const planned = planImport(parsed.file, index, mapping);

  if (!planned.ok)
    return {
      ok: false,
      reason: "unknown",
      names: planned.unknown,
      review: await reviewOfBatch(db, userId, batch, parsed.file, index),
    };

  const written = await writePlan(db, userId, parsed.file.source, planned.plan.workouts, nowIso);

  await deleteImportBatch(db, batchId, userId);

  return {
    ok: true,
    counts: {
      imported: written.imported,
      skipped: written.skipped,
      sets: written.sets,
      skippedSets: planned.plan.counts.skippedSets,
      skippedNames: planned.plan.counts.skippedNames,
    },
  };
}
