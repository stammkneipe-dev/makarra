import { sha256Hex } from "../auth";
import { existingDedupeKeys, importedWorkoutStatement } from "../db/imports";
import { sessionStatements } from "../db/sessions";
import type { NewSession } from "../db/sessions";
import type { PlannedWorkout } from "../domain/import/plan";
import type { ImportSource } from "../domain/import/types";

/** Workouts per D1 batch: enough to keep a big export to few round trips, small enough to retry. */
const CHUNK_WORKOUTS = 20;

/**
 * The idempotency key: a hash of the source and the workout's own identity, so re-uploading the
 * same export yields the same keys and importing it twice adds nothing.
 */
export function dedupeKey(source: ImportSource, sourceId: string): Promise<string> {
  return sha256Hex(source + "\n" + sourceId);
}

export function keysOf(
  source: ImportSource,
  workouts: readonly { readonly sourceId: string }[],
): Promise<string[]> {
  return Promise.all(workouts.map((workout) => dedupeKey(source, workout.sourceId)));
}

interface PreparedWorkout {
  readonly workout: PlannedWorkout;
  readonly key: string;
  readonly sessionId: string;
}

function statementsFor(
  db: Readonly<D1Database>,
  userId: string,
  source: ImportSource,
  prepared: Readonly<PreparedWorkout>,
  nowIso: string,
): D1PreparedStatement[] {
  const session: NewSession = {
    id: prepared.sessionId,
    userId,
    clientRequestId: null,
    performedOn: prepared.workout.performedOn,
    notes: prepared.workout.notes,
    nowIso,
    type: "strength",
    exercises: prepared.workout.entries.map((entry) => ({
      exercise_id: entry.exerciseId,
      warmup_sets: entry.warmupSets,
      sets: entry.sets,
    })),
  };

  return [
    ...sessionStatements(db, session),
    importedWorkoutStatement(db, {
      userId,
      source,
      dedupeKey: prepared.key,
      sessionId: prepared.sessionId,
      importedAt: nowIso,
    }),
  ];
}

function chunksOf<T>(items: readonly T[], size: number): T[][] {
  const chunks: T[][] = [];

  for (let start = 0; start < items.length; start += size)
    chunks.push(items.slice(start, start + size));

  return chunks;
}

/**
 * The retry path of a failed batch: insert one workout at a time, skipping one a concurrent import
 * won in the meantime and rethrowing anything else.
 */
async function insertOneByOne(
  db: Readonly<D1Database>,
  userId: string,
  source: ImportSource,
  group: readonly PreparedWorkout[],
  nowIso: string,
): Promise<number> {
  let imported = 0;

  for (const prepared of group) {
    // oxlint-disable-next-line no-await-in-loop -- the retry path is one workout at a time; each insert must see the previous dedupe row.
    const existing = await existingDedupeKeys(db, userId, source, [prepared.key]);

    if (existing.has(prepared.key)) continue;

    try {
      // oxlint-disable-next-line no-await-in-loop -- one transaction per workout, in file order.
      await db.batch(statementsFor(db, userId, source, prepared, nowIso));
      imported += 1;
    } catch (error) {
      // oxlint-disable-next-line no-await-in-loop -- tells a lost race from a real failure before rethrowing.
      const now = await existingDedupeKeys(db, userId, source, [prepared.key]);

      if (!now.has(prepared.key)) throw error;
    }
  }

  return imported;
}

async function insertPlanned(
  db: Readonly<D1Database>,
  userId: string,
  source: ImportSource,
  planned: readonly PreparedWorkout[],
  nowIso: string,
): Promise<number> {
  let imported = 0;

  for (const group of chunksOf(planned, CHUNK_WORKOUTS)) {
    try {
      // oxlint-disable-next-line no-await-in-loop -- chunks are written in order; a failed chunk retries before the next.
      await db.batch(
        group.flatMap((prepared) => statementsFor(db, userId, source, prepared, nowIso)),
      );
      imported += group.length;
    } catch {
      // oxlint-disable-next-line no-await-in-loop -- the fallback of this chunk belongs before the next chunk.
      imported += await insertOneByOne(db, userId, source, group, nowIso);
    }
  }

  return imported;
}

function setCountOf(workout: Readonly<PlannedWorkout>): number {
  return workout.entries.reduce(
    (total, entry) => total + entry.warmupSets.length + entry.sets.length,
    0,
  );
}

export interface Written {
  readonly imported: number;
  readonly skipped: number;
  readonly sets: number;
}

/** Inserts the workouts the user does not have yet and counts what that was worth. */
export async function writePlan(
  db: Readonly<D1Database>,
  userId: string,
  source: ImportSource,
  workouts: readonly PlannedWorkout[],
  nowIso: string,
): Promise<Written> {
  const keys = await keysOf(source, workouts);
  const existing = await existingDedupeKeys(db, userId, source, keys);
  const prepared: PreparedWorkout[] = [];

  for (const [position, workout] of workouts.entries()) {
    const key = keys[position];

    if (key === undefined || existing.has(key)) continue;

    prepared.push({ workout, key, sessionId: crypto.randomUUID() });
  }

  const imported = await insertPlanned(db, userId, source, prepared, nowIso);
  let sets = 0;

  for (const item of prepared) sets += setCountOf(item.workout);

  return { imported, skipped: workouts.length - prepared.length, sets };
}
