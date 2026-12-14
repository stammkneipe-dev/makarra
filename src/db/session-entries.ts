import type { z } from "zod";
import type { Locale } from "../domain/locale";
import { entryRowSchema, namedEntryRowSchema, setRowSchema } from "../set-schemas";
import type { LoggedSet } from "../domain/set-kind";
import { splitSets } from "../domain/warmups";
import type { SessionExercise, SetEntry } from "../types";
import { displayNameColumn, displayNameJoin } from "./exercise-display";

export type NewSet = LoggedSet;

export interface NewEntry {
  readonly exercise_id: string;
  readonly notes?: string | null | undefined;
  readonly superset?: number | null | undefined;
  readonly warmup_sets: readonly NewSet[];
  readonly sets: readonly NewSet[];
}

export interface OwnedEntry {
  readonly id: string;
  readonly sessionId: string;
  readonly exerciseId: string;
  readonly position: number;
  readonly notes: string | null;
  readonly superset: number | null;
}

/** Entry ids inside training sessions of the user bound to ?2. */
export const OWNED_ENTRY_IDS =
  "SELECT se.id FROM session_exercises se JOIN sessions_data sd ON sd.id = se.session_id" +
  " WHERE sd.user_id = ?2";

export const SET_COLUMNS =
  "id, session_exercise_id, set_number, reps, weight_kg, duration_s, distance_m, level, warmup";

/** Bumps updated_at of the session that owns the entry bound to ?1, so an edited child shows as an edited session. */
export function touchByEntry(
  db: Readonly<D1Database>,
  entryId: string,
  nowIso: string,
): D1PreparedStatement {
  return db
    .prepare(
      "UPDATE sessions_data SET updated_at = ?2" +
        " WHERE id = (SELECT session_id FROM session_exercises WHERE id = ?1)",
    )
    .bind(entryId, nowIso);
}

export function toSetEntry(row: Readonly<z.infer<typeof setRowSchema>>): SetEntry {
  return {
    id: row.id,
    set_number: row.set_number,
    reps: row.reps,
    weight_kg: row.weight_kg,
    duration_s: row.duration_s,
    distance_m: row.distance_m,
    level: row.level,
    warmup: row.warmup,
  };
}

/** Set numbers run from 1: warm-ups first, then work sets. */
export function setStatements(
  db: Readonly<D1Database>,
  entryId: string,
  entry: Readonly<Pick<NewEntry, "warmup_sets" | "sets">>,
): D1PreparedStatement[] {
  return [...entry.warmup_sets, ...entry.sets].map((set, index) =>
    db
      .prepare("INSERT INTO sets (" + SET_COLUMNS + ") VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)")
      .bind(
        crypto.randomUUID(),
        entryId,
        index + 1,
        set.reps,
        set.weight_kg,
        set.duration_s,
        set.distance_m,
        set.level,
        set.warmup ? 1 : 0,
      ),
  );
}

/** Positions run from 1 in array order. */
export function entryStatements(
  db: Readonly<D1Database>,
  sessionId: string,
  entries: readonly NewEntry[],
): D1PreparedStatement[] {
  return entries.flatMap((entry, index) => {
    const entryId = crypto.randomUUID();

    return [
      db
        .prepare(
          "INSERT INTO session_exercises (id, session_id, exercise_id, position, notes, superset)" +
            " VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
        )
        .bind(
          entryId,
          sessionId,
          entry.exercise_id,
          index + 1,
          entry.notes ?? null,
          entry.superset ?? null,
        ),
      ...setStatements(db, entryId, entry),
    ];
  });
}

function groupSets(
  rows: readonly Readonly<z.infer<typeof setRowSchema>>[],
): Map<string, SetEntry[]> {
  const setsByEntry = new Map<string, SetEntry[]>();

  for (const row of rows) {
    const list = setsByEntry.get(row.session_exercise_id) ?? [];
    list.push(toSetEntry(row));
    setsByEntry.set(row.session_exercise_id, list);
  }

  return setsByEntry;
}

/** Entries with their sets, grouped by session id, ordered by position and set number. */
export async function loadEntries(
  db: Readonly<D1Database>,
  sessionIds: readonly string[],
  locale: Locale,
): Promise<Map<string, SessionExercise[]>> {
  const ids = JSON.stringify(sessionIds);

  const [entryResult, setResult] = await Promise.all([
    db
      .prepare(
        "SELECT se.id, se.session_id, se.exercise_id, se.position, se.notes, se.superset, e.name AS exercise_name, e.name_de AS exercise_name_de," +
          displayNameColumn(2) +
          ", e.measure AS exercise_measure, e.equipment AS exercise_equipment FROM session_exercises se JOIN exercises e ON e.id = se.exercise_id" +
          displayNameJoin(2) +
          " WHERE se.session_id IN (SELECT value FROM json_each(?1)) ORDER BY se.position",
      )
      .bind(ids, locale)
      .all(),
    db
      .prepare(
        "SELECT s.id, s.session_exercise_id, s.set_number, s.reps, s.weight_kg, s.duration_s," +
          " s.distance_m, s.level, s.warmup FROM sets s JOIN session_exercises se ON se.id = s.session_exercise_id" +
          " WHERE se.session_id IN (SELECT value FROM json_each(?1)) ORDER BY s.set_number",
      )
      .bind(ids)
      .all(),
  ]);

  const setRows: z.infer<typeof setRowSchema>[] = [];

  for (const raw of setResult.results) setRows.push(setRowSchema.parse(raw));

  const setsByEntry = groupSets(setRows);
  const bySession = new Map<string, SessionExercise[]>();

  for (const raw of entryResult.results) {
    const { session_id: sessionId, ...entry } = namedEntryRowSchema.parse(raw);
    const list = bySession.get(sessionId) ?? [];

    list.push({ ...entry, ...splitSets(setsByEntry.get(entry.id) ?? []) });
    bySession.set(sessionId, list);
  }

  return bySession;
}

export async function findOwnedEntry(
  db: Readonly<D1Database>,
  entryId: string,
  userId: string,
): Promise<OwnedEntry | undefined> {
  const raw = await db
    .prepare(
      "SELECT id, session_id, exercise_id, position, notes, superset FROM session_exercises" +
        " WHERE id = ?1 AND id IN (" +
        OWNED_ENTRY_IDS +
        ")",
    )
    .bind(entryId, userId)
    .first();

  if (raw === null) return undefined;

  const row = entryRowSchema.parse(raw);

  return {
    id: row.id,
    sessionId: row.session_id,
    exerciseId: row.exercise_id,
    position: row.position,
    notes: row.notes,
    superset: row.superset,
  };
}

export async function readEntry(
  db: Readonly<D1Database>,
  entry: Readonly<OwnedEntry>,
  locale: Locale,
): Promise<SessionExercise | undefined> {
  const entries = await loadEntries(db, [entry.sessionId], locale);

  for (const candidate of entries.get(entry.sessionId) ?? []) {
    if (candidate.id === entry.id) return candidate;
  }

  return undefined;
}

/** Appends the entry after the session's highest position. */
export async function insertEntry(
  db: Readonly<D1Database>,
  sessionId: string,
  entry: Readonly<NewEntry>,
  nowIso: string,
): Promise<OwnedEntry> {
  const entryId = crypto.randomUUID();

  const [inserted] = await db.batch([
    db
      .prepare(
        "INSERT INTO session_exercises (id, session_id, exercise_id, position, notes, superset)" +
          " SELECT ?1, ?2, ?3, COALESCE(MAX(position), 0) + 1, ?4, ?5 FROM session_exercises" +
          " WHERE session_id = ?2 RETURNING position",
      )
      .bind(entryId, sessionId, entry.exercise_id, entry.notes ?? null, entry.superset ?? null),
    ...setStatements(db, entryId, entry),
    touchByEntry(db, entryId, nowIso),
  ]);

  const position = entryRowSchema.pick({ position: true }).parse(inserted?.results[0]).position;

  return {
    id: entryId,
    sessionId,
    exerciseId: entry.exercise_id,
    position,
    notes: entry.notes ?? null,
    superset: entry.superset ?? null,
  };
}

export async function positionTaken(
  db: Readonly<D1Database>,
  entry: Readonly<OwnedEntry>,
): Promise<boolean> {
  const raw = await db
    .prepare(
      "SELECT 1 AS taken FROM session_exercises WHERE session_id = ?1 AND position = ?2 AND id <> ?3",
    )
    .bind(entry.sessionId, entry.position, entry.id)
    .first();

  return raw !== null;
}

export async function updateEntry(
  db: Readonly<D1Database>,
  entry: Readonly<OwnedEntry>,
  userId: string,
  nowIso: string,
): Promise<void> {
  await db.batch([
    db
      .prepare(
        "UPDATE session_exercises SET exercise_id = ?3, position = ?4, notes = ?5, superset = ?6" +
          " WHERE id = ?1 AND id IN (" +
          OWNED_ENTRY_IDS +
          ")",
      )
      .bind(entry.id, userId, entry.exerciseId, entry.position, entry.notes, entry.superset),
    touchByEntry(db, entry.id, nowIso),
  ]);
}

export async function deleteEntry(
  db: Readonly<D1Database>,
  entryId: string,
  userId: string,
  nowIso: string,
): Promise<void> {
  // The touch runs first: it finds the session through the entry that the delete removes.
  await db.batch([
    touchByEntry(db, entryId, nowIso),
    db
      .prepare("DELETE FROM session_exercises WHERE id = ?1 AND id IN (" + OWNED_ENTRY_IDS + ")")
      .bind(entryId, userId),
  ]);
}
