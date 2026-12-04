import { z } from "zod";
import type { ExerciseSettingRow } from "../exercise-schemas";
import { exerciseSettingRowSchema } from "../exercise-schemas";
import type { ExerciseSetting, ExerciseSettings } from "../types";

const SETTINGS_SELECT =
  "SELECT exercise_id, label, value, updated_at FROM exercise_settings WHERE user_id = ?1";

const rowsSchema = z.array(exerciseSettingRowSchema);

/** Groups rows already ordered by exercise_id and position into one list per exercise. */
function grouped(rows: readonly Readonly<ExerciseSettingRow>[]): ExerciseSettings[] {
  const lists = new Map<string, ExerciseSettings>();

  for (const row of rows) {
    const list = lists.get(row.exercise_id) ?? {
      exercise_id: row.exercise_id,
      settings: [],
      updated_at: row.updated_at,
    };

    list.settings.push({ label: row.label, value: row.value });
    lists.set(row.exercise_id, list);
  }

  return [...lists.values()];
}

/** The user's list for one exercise; empty when none is stored. */
export async function findExerciseSettings(
  db: Readonly<D1Database>,
  userId: string,
  exerciseId: string,
): Promise<ExerciseSettings> {
  const result = await db
    .prepare(SETTINGS_SELECT + " AND exercise_id = ?2 ORDER BY position")
    .bind(userId, exerciseId)
    .all();

  return (
    grouped(rowsSchema.parse(result.results))[0] ?? {
      exercise_id: exerciseId,
      settings: [],
      updated_at: null,
    }
  );
}

/** Every non-empty list of the user, by exercise id; for the export and MCP session reads. */
export async function allExerciseSettings(
  db: Readonly<D1Database>,
  userId: string,
): Promise<ExerciseSettings[]> {
  const result = await db
    .prepare(SETTINGS_SELECT + " ORDER BY exercise_id, position")
    .bind(userId)
    .all();

  return grouped(rowsSchema.parse(result.results));
}

/** Replaces the list in one batch; the caller has checked the exercise and the limits. */
export async function replaceExerciseSettings(
  db: Readonly<D1Database>,
  userId: string,
  exerciseId: string,
  settings: readonly Readonly<ExerciseSetting>[],
  nowIso: string,
): Promise<ExerciseSettings> {
  const insert = db.prepare(
    "INSERT INTO exercise_settings (user_id, exercise_id, label, value, position, updated_at)" +
      " VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
  );

  await db.batch([
    db
      .prepare("DELETE FROM exercise_settings WHERE user_id = ?1 AND exercise_id = ?2")
      .bind(userId, exerciseId),
    ...settings.map((setting, position) =>
      insert.bind(userId, exerciseId, setting.label, setting.value, position, nowIso),
    ),
  ]);

  return {
    exercise_id: exerciseId,
    settings: settings.map((setting) => ({ label: setting.label, value: setting.value })),
    updated_at: settings.length === 0 ? null : nowIso,
  };
}
