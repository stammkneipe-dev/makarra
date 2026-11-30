import { setRowSchema } from "../schemas";
import type { SetEntry } from "../types";
import type { NewSet } from "./session-entries";
import { OWNED_ENTRY_IDS, SET_COLUMNS, toSetEntry } from "./session-entries";

/** Appends the set after the entry's highest set number. */
export async function insertSet(
  db: Readonly<D1Database>,
  entryId: string,
  set: Readonly<NewSet>,
): Promise<SetEntry> {
  const raw = await db
    .prepare(
      "INSERT INTO sets (" +
        SET_COLUMNS +
        ") SELECT ?1, ?2, COALESCE(MAX(set_number), 0) + 1, ?3, ?4 FROM sets" +
        " WHERE session_exercise_id = ?2 RETURNING " +
        SET_COLUMNS,
    )
    .bind(crypto.randomUUID(), entryId, set.reps, set.weight_kg)
    .first();

  return toSetEntry(setRowSchema.parse(raw));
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
): Promise<void> {
  await db
    .prepare(
      "UPDATE sets SET reps = ?3, weight_kg = ?4 WHERE id = ?1 AND session_exercise_id IN (" +
        OWNED_ENTRY_IDS +
        ")",
    )
    .bind(set.id, userId, set.reps, set.weight_kg)
    .run();
}

export async function deleteSet(
  db: Readonly<D1Database>,
  setId: string,
  userId: string,
): Promise<void> {
  await db
    .prepare("DELETE FROM sets WHERE id = ?1 AND session_exercise_id IN (" + OWNED_ENTRY_IDS + ")")
    .bind(setId, userId)
    .run();
}
