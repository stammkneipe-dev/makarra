import type { z } from "zod";
import { entryRowSchema, namedEntryRowSchema, setRowSchema } from "../schemas";
import type { SessionExercise, SetEntry } from "../types";

export interface NewSet {
  readonly reps: number;
  readonly weight_kg: number;
}

export interface NewEntry {
  readonly exercise_id: string;
  readonly notes?: string | null | undefined;
  readonly sets: readonly NewSet[];
}

export interface OwnedEntry {
  readonly id: string;
  readonly sessionId: string;
  readonly exerciseId: string;
  readonly position: number;
  readonly notes: string | null;
}

/** Entry ids inside training sessions of the user bound to ?2. */
export const OWNED_ENTRY_IDS =
  "SELECT se.id FROM session_exercises se JOIN sessions_data sd ON sd.id = se.session_id" +
  " WHERE sd.user_id = ?2";

export const SET_COLUMNS = "id, session_exercise_id, set_number, reps, weight_kg";

export function toSetEntry(row: Readonly<z.infer<typeof setRowSchema>>): SetEntry {
  return { id: row.id, set_number: row.set_number, reps: row.reps, weight_kg: row.weight_kg };
}

/** Set numbers run from 1 in array order. */
export function setStatements(
  db: Readonly<D1Database>,
  entryId: string,
  sets: readonly NewSet[],
): D1PreparedStatement[] {
  return sets.map((set, index) =>
    db
      .prepare("INSERT INTO sets (" + SET_COLUMNS + ") VALUES (?1, ?2, ?3, ?4, ?5)")
      .bind(crypto.randomUUID(), entryId, index + 1, set.reps, set.weight_kg),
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
          "INSERT INTO session_exercises (id, session_id, exercise_id, position, notes)" +
            " VALUES (?1, ?2, ?3, ?4, ?5)",
        )
        .bind(entryId, sessionId, entry.exercise_id, index + 1, entry.notes ?? null),
      ...setStatements(db, entryId, entry.sets),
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
): Promise<Map<string, SessionExercise[]>> {
  const ids = JSON.stringify(sessionIds);

  const [entryResult, setResult] = await Promise.all([
    db
      .prepare(
        "SELECT se.id, se.session_id, se.exercise_id, se.position, se.notes, e.name AS exercise_name, e.name_de AS exercise_name_de" +
          " FROM session_exercises se JOIN exercises e ON e.id = se.exercise_id" +
          " WHERE se.session_id IN (SELECT value FROM json_each(?1)) ORDER BY se.position",
      )
      .bind(ids)
      .all(),
    db
      .prepare(
        "SELECT s.id, s.session_exercise_id, s.set_number, s.reps, s.weight_kg" +
          " FROM sets s JOIN session_exercises se ON se.id = s.session_exercise_id" +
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
    const row = namedEntryRowSchema.parse(raw);
    const list = bySession.get(row.session_id) ?? [];
    list.push({
      id: row.id,
      exercise_id: row.exercise_id,
      exercise_name: row.exercise_name,
      exercise_name_de: row.exercise_name_de,
      position: row.position,
      notes: row.notes,
      sets: setsByEntry.get(row.id) ?? [],
    });
    bySession.set(row.session_id, list);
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
      "SELECT id, session_id, exercise_id, position, notes FROM session_exercises" +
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
  };
}

export async function readEntry(
  db: Readonly<D1Database>,
  entry: Readonly<OwnedEntry>,
): Promise<SessionExercise | undefined> {
  const entries = await loadEntries(db, [entry.sessionId]);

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
): Promise<OwnedEntry> {
  const entryId = crypto.randomUUID();

  const [inserted] = await db.batch([
    db
      .prepare(
        "INSERT INTO session_exercises (id, session_id, exercise_id, position, notes)" +
          " SELECT ?1, ?2, ?3, COALESCE(MAX(position), 0) + 1, ?4 FROM session_exercises" +
          " WHERE session_id = ?2 RETURNING position",
      )
      .bind(entryId, sessionId, entry.exercise_id, entry.notes ?? null),
    ...setStatements(db, entryId, entry.sets),
  ]);

  const position = entryRowSchema.pick({ position: true }).parse(inserted?.results[0]).position;

  return {
    id: entryId,
    sessionId,
    exerciseId: entry.exercise_id,
    position,
    notes: entry.notes ?? null,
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
): Promise<void> {
  await db
    .prepare(
      "UPDATE session_exercises SET exercise_id = ?3, position = ?4, notes = ?5" +
        " WHERE id = ?1 AND id IN (" +
        OWNED_ENTRY_IDS +
        ")",
    )
    .bind(entry.id, userId, entry.exerciseId, entry.position, entry.notes)
    .run();
}

export async function deleteEntry(
  db: Readonly<D1Database>,
  entryId: string,
  userId: string,
): Promise<void> {
  await db
    .prepare("DELETE FROM session_exercises WHERE id = ?1 AND id IN (" + OWNED_ENTRY_IDS + ")")
    .bind(entryId, userId)
    .run();
}
