import type { z } from "zod";
import type { setRowSchema } from "../set-schemas";
import type { SetEntry } from "../types";

export const SET_COLUMNS =
  "id, session_exercise_id, set_number, reps, weight_kg, duration_s, distance_m, level, warmup," +
  " set_type, rpe, rir";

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
    set_type: row.set_type,
    rpe: row.rpe,
    rir: row.rir,
  };
}
