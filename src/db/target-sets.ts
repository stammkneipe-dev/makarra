import type { TargetSet } from "../domain/set-kind";
import { WARMUP_REST_SECONDS } from "../domain/warmups";

/** Rest after a work set when the client sends none. */
const DEFAULT_REST_SECONDS = 120;

export type NewTargetSet = TargetSet & { readonly rest_seconds?: number | undefined };

/** Target sets of one plan or template exercise: warm-ups first, then work sets. */
export type TargetSets = Readonly<{
  warmup_sets: readonly NewTargetSet[];
  sets: readonly NewTargetSet[];
}>;

/** The two target set tables; plan and template sets share their columns. */
type TargetTable =
  | { readonly table: "plan_sets"; readonly parent: "plan_exercise_id" }
  | { readonly table: "template_sets"; readonly parent: "template_exercise_id" };

/** Set numbers run from 1: warm-ups (60 s rest by default) first, then work sets (120 s). */
export function targetSetStatements(
  db: Readonly<D1Database>,
  target: TargetTable,
  parentId: string,
  exercise: TargetSets,
): D1PreparedStatement[] {
  return [...exercise.warmup_sets, ...exercise.sets].map((set, index) =>
    db
      .prepare(
        "INSERT INTO " +
          target.table +
          " (id, " +
          target.parent +
          ", set_number, reps, weight_kg, rest_seconds, duration_s, distance_m, level, warmup)" +
          " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10)",
      )
      .bind(
        crypto.randomUUID(),
        parentId,
        index + 1,
        set.reps,
        set.weight_kg,
        set.rest_seconds ?? (set.warmup ? WARMUP_REST_SECONDS : DEFAULT_REST_SECONDS),
        set.duration_s,
        set.distance_m,
        set.level,
        set.warmup ? 1 : 0,
      ),
  );
}
