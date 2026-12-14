import type { z } from "zod";
import {
  dayCountRowSchema,
  exerciseUseRowSchema,
  historyEntryRowSchema,
  setSnapshotRowSchema,
} from "../schemas";
import { setRowSchema } from "../set-schemas";
import { splitSets } from "../domain/warmups";
import type { DayCount } from "../domain/weeks";
import type { ExerciseUse } from "../domain/similar-exercises";
import type { DateString, HistoryEntry, SetEntry, SetSnapshot } from "../types";
import { SET_COLUMNS, toSetEntry } from "./session-entries";
import { bestEstimate, repSets } from "../domain/one-rep-max";
import { COUNTED_SESSION_SQL, WORK_SET_SQL } from "./work-sets";

const SNAPSHOT_SELECT =
  "SELECT sd.id AS session_id, sd.performed_on, s.set_number, s.reps, s.weight_kg, s.duration_s" +
  " FROM sets s JOIN session_exercises se ON se.id = s.session_exercise_id" +
  " JOIN sessions_data sd ON sd.id = se.session_id";

async function snapshots(statement: Readonly<D1PreparedStatement>): Promise<SetSnapshot[]> {
  const result = await statement.all();
  const sets: SetSnapshot[] = [];

  for (const raw of result.results) sets.push(setSnapshotRowSchema.parse(raw));

  return sets;
}

/** Every work set the user logged on the exercise; warm-ups never set a personal best. */
export function exerciseSets(
  db: Readonly<D1Database>,
  exerciseId: string,
  userId: string,
): Promise<SetSnapshot[]> {
  return snapshots(
    db
      .prepare(
        SNAPSHOT_SELECT + " WHERE se.exercise_id = ?1 AND sd.user_id = ?2 AND " + WORK_SET_SQL,
      )
      .bind(exerciseId, userId),
  );
}

/** The work sets of the exercise in the user's latest strength session with a work set of it. */
export function latestExerciseSets(
  db: Readonly<D1Database>,
  exerciseId: string,
  userId: string,
): Promise<SetSnapshot[]> {
  return snapshots(
    db
      .prepare(
        SNAPSHOT_SELECT +
          " WHERE se.exercise_id = ?1 AND " +
          WORK_SET_SQL +
          " AND sd.id = (" +
          "SELECT sd2.id FROM sessions_data sd2 JOIN session_exercises se2 ON se2.session_id = sd2.id" +
          " WHERE se2.exercise_id = ?1 AND sd2.user_id = ?2 AND sd2.type = 'strength'" +
          " AND EXISTS (SELECT 1 FROM sets s WHERE s.session_exercise_id = se2.id AND " +
          WORK_SET_SQL +
          ")" +
          " ORDER BY sd2.performed_on DESC, sd2.created_at DESC, sd2.id LIMIT 1)" +
          " ORDER BY s.set_number",
      )
      .bind(exerciseId, userId),
  );
}

type HistoryEntryRow = z.infer<typeof historyEntryRowSchema>;

async function historySets(
  db: Readonly<D1Database>,
  entryIds: readonly string[],
): Promise<Map<string, SetEntry[]>> {
  const result = await db
    .prepare(
      "SELECT " +
        SET_COLUMNS +
        " FROM sets" +
        " WHERE session_exercise_id IN (SELECT value FROM json_each(?1)) ORDER BY set_number",
    )
    .bind(JSON.stringify(entryIds))
    .all();

  const byEntry = new Map<string, SetEntry[]>();

  for (const raw of result.results) {
    const row = setRowSchema.parse(raw);
    const list = byEntry.get(row.session_exercise_id) ?? [];
    list.push(toSetEntry(row));
    byEntry.set(row.session_exercise_id, list);
  }

  return byEntry;
}

/** One item per session entry of the exercise, newest performed_on first. */
export async function exerciseHistory(
  db: Readonly<D1Database>,
  exerciseId: string,
  userId: string,
  limit: number,
): Promise<HistoryEntry[]> {
  const result = await db
    .prepare(
      "SELECT se.id, sd.id AS session_id, sd.performed_on FROM session_exercises se" +
        " JOIN sessions_data sd ON sd.id = se.session_id" +
        " WHERE se.exercise_id = ?1 AND sd.user_id = ?2" +
        " ORDER BY sd.performed_on DESC, sd.created_at DESC, se.position LIMIT ?3",
    )
    .bind(exerciseId, userId, limit)
    .all();

  const rows: HistoryEntryRow[] = [];

  for (const raw of result.results) rows.push(historyEntryRowSchema.parse(raw));

  const sets =
    rows.length === 0
      ? new Map<string, SetEntry[]>()
      : await historySets(
          db,
          rows.map((row) => row.id),
        );

  return rows.map((row) => {
    const split = splitSets(sets.get(row.id) ?? []);

    return Object.assign({ session_id: row.session_id, performed_on: row.performed_on }, split, {
      e1rm: bestEstimate(repSets(split.sets)),
    });
  });
}

/**
 * The day of the user's latest session with each exercise, for the swap ranking (issue #276). An
 * exercise never trained is absent; every session type counts, since cardio history is history too.
 */
export async function exerciseLastUsed(
  db: Readonly<D1Database>,
  userId: string,
): Promise<ExerciseUse[]> {
  const result = await db
    .prepare(
      "SELECT se.exercise_id, MAX(sd.performed_on) AS last_used_on FROM session_exercises se" +
        " JOIN sessions_data sd ON sd.id = se.session_id" +
        " WHERE sd.user_id = ?1 GROUP BY se.exercise_id",
    )
    .bind(userId)
    .all();

  const uses: ExerciseUse[] = [];

  for (const raw of result.results) uses.push(exerciseUseRowSchema.parse(raw));

  return uses;
}

/**
 * Counted sessions per date and type with their minutes and swim meters, from <= performed_on <= to;
 * a warm-up-only session does not count.
 */
export async function sessionDayCounts(
  db: Readonly<D1Database>,
  userId: string,
  from: DateString,
  to: DateString,
): Promise<DayCount[]> {
  const result = await db
    .prepare(
      "SELECT performed_on, type, count(*) AS n, coalesce(sum(duration_min), 0) AS minutes," +
        " coalesce(sum(distance_m), 0) AS distance_m FROM sessions_data" +
        " WHERE user_id = ?1 AND performed_on BETWEEN ?2 AND ?3 AND " +
        COUNTED_SESSION_SQL +
        " GROUP BY performed_on, type",
    )
    .bind(userId, from, to)
    .all();

  const days: DayCount[] = [];

  for (const raw of result.results) days.push(dayCountRowSchema.parse(raw));

  return days;
}
