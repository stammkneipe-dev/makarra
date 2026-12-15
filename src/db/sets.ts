import { setKindRowSchema, setRowSchema } from "../set-schemas";
import { setKindOf } from "../domain/set-kind";
import type { SetEntry, SetKind } from "../types";
import type { NewSet } from "./session-entries";
import { OWNED_ENTRY_IDS, touchByEntry } from "./session-entries";
import { SET_COLUMNS, toSetEntry } from "./set-row";

/** Bumps updated_at of the session that owns the set bound to ?1. */
function touchBySet(db: Readonly<D1Database>, setId: string, nowIso: string): D1PreparedStatement {
  return db
    .prepare(
      "UPDATE sessions_data SET updated_at = ?2 WHERE id = (SELECT se.session_id" +
        " FROM sets s JOIN session_exercises se ON se.id = s.session_exercise_id WHERE s.id = ?1)",
    )
    .bind(setId, nowIso);
}

/** Appends the set after the entry's highest set number. */
export async function insertSet(
  db: Readonly<D1Database>,
  entryId: string,
  set: Readonly<NewSet>,
  nowIso: string,
): Promise<SetEntry> {
  const [inserted] = await db.batch([
    db
      .prepare(
        "INSERT INTO sets (" +
          SET_COLUMNS +
          ") SELECT ?1, ?2, COALESCE(MAX(set_number), 0) + 1, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11" +
          " FROM sets WHERE session_exercise_id = ?2 RETURNING " +
          SET_COLUMNS,
      )
      .bind(
        crypto.randomUUID(),
        entryId,
        set.reps,
        set.weight_kg,
        set.duration_s,
        set.distance_m,
        set.level,
        set.warmup ? 1 : 0,
        set.set_type,
        set.rpe,
        set.rir,
      ),
    touchByEntry(db, entryId, nowIso),
  ]);

  return toSetEntry(setRowSchema.parse(inserted?.results[0]));
}

export async function findOwnedSet(
  db: Readonly<D1Database>,
  setId: string,
  userId: string,
): Promise<SetEntry | undefined> {
  const raw = await db
    .prepare(
      "SELECT " +
        SET_COLUMNS +
        " FROM sets WHERE id = ?1 AND session_exercise_id IN (" +
        OWNED_ENTRY_IDS +
        ")",
    )
    .bind(setId, userId)
    .first();

  return raw === null ? undefined : toSetEntry(setRowSchema.parse(raw));
}

export async function updateSet(
  db: Readonly<D1Database>,
  set: Readonly<SetEntry>,
  userId: string,
  nowIso: string,
): Promise<void> {
  await db.batch([
    db
      .prepare(
        "UPDATE sets SET reps = ?3, weight_kg = ?4, duration_s = ?5, distance_m = ?6, level = ?7," +
          " warmup = ?8, set_type = ?9, rpe = ?10, rir = ?11" +
          " WHERE id = ?1 AND session_exercise_id IN (" +
          OWNED_ENTRY_IDS +
          ")",
      )
      .bind(
        set.id,
        userId,
        set.reps,
        set.weight_kg,
        set.duration_s,
        set.distance_m,
        set.level,
        set.warmup ? 1 : 0,
        set.set_type,
        set.rpe,
        set.rir,
      ),
    touchBySet(db, set.id, nowIso),
  ]);
}

export async function deleteSet(
  db: Readonly<D1Database>,
  setId: string,
  userId: string,
  nowIso: string,
): Promise<void> {
  // The touch runs first: it finds the session through the set that the delete removes.
  await db.batch([
    touchBySet(db, setId, nowIso),
    db
      .prepare(
        "DELETE FROM sets WHERE id = ?1 AND session_exercise_id IN (" + OWNED_ENTRY_IDS + ")",
      )
      .bind(setId, userId),
  ]);
}

/** The set kind of the exercise that owns the user's set, or undefined for a set that is not theirs. */
export async function ownedSetKind(
  db: Readonly<D1Database>,
  setId: string,
  userId: string,
): Promise<SetKind | undefined> {
  const raw = await db
    .prepare(
      "SELECT e.kind, e.measure FROM sets s JOIN session_exercises se ON se.id = s.session_exercise_id" +
        " JOIN exercises e ON e.id = se.exercise_id WHERE s.id = ?1 AND se.id IN (" +
        OWNED_ENTRY_IDS +
        ")",
    )
    .bind(setId, userId)
    .first();

  return raw === null ? undefined : setKindOf(setKindRowSchema.parse(raw));
}
