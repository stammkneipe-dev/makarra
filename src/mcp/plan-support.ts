import type { z } from "zod";
import type { Routine } from "../domain/routines";
import type { planExerciseCreateSchema } from "../plan-schemas";

/** The plan list row: enough to pick a plan, without the exercises detail carries. */
export interface PlanSummaryInput {
  readonly id: string;
  readonly planned_on: string;
  readonly title: string;
  readonly status: "planned" | "done" | "skipped";
  readonly session_id: string | null;
  readonly program_run_id: string | null;
  readonly program_session: number | null;
  readonly created_by_name?: string | null;
  readonly exercises: readonly unknown[];
}

export type PlanSummary = {
  id: string;
  planned_on: string;
  title: string;
  status: "planned" | "done" | "skipped";
  session_id?: string;
  program_run_id?: string;
  program_session?: number;
  created_by_name?: string;
  exercise_count: number;
};

export function planSummary(plan: PlanSummaryInput): PlanSummary {
  const out: PlanSummary = {
    id: plan.id,
    planned_on: plan.planned_on,
    title: plan.title,
    status: plan.status,
    exercise_count: plan.exercises.length,
  };

  if (plan.session_id !== null) out.session_id = plan.session_id;

  if (plan.program_run_id !== null) out.program_run_id = plan.program_run_id;

  if (plan.program_session !== null) out.program_session = plan.program_session;

  if (plan.created_by_name !== null && plan.created_by_name !== undefined)
    out.created_by_name = plan.created_by_name;

  return out;
}

export type PlanExerciseBody = z.input<typeof planExerciseCreateSchema>;

type PlanSetBody = PlanExerciseBody["sets"][number];

/**
 * A strength set carries no interval fields; set-kind refuses them on strength exercises. A time
 * set carries its hold only, set-kind refuses distance and level there.
 */
export function planSetBody(
  set: Readonly<Routine["exercises"][number]["sets"][number]>,
): PlanSetBody {
  const target = { reps: set.reps, weight_kg: set.weight_kg, rest_seconds: set.rest_seconds };

  if (set.duration_s === null) return target;

  if (set.distance_m === null && set.level === null)
    return { ...target, duration_s: set.duration_s };

  return { ...target, duration_s: set.duration_s, distance_m: set.distance_m, level: set.level };
}

/** The template's exercises as plan create exercises: same order, warm-ups, sets, and target weights. */
export function templateExercises(template: Readonly<Routine>): PlanExerciseBody[] {
  return template.exercises.map((exercise) => ({
    exercise_id: exercise.exercise_id,
    notes: exercise.notes,
    superset: exercise.superset,
    warmup_sets: exercise.warmup_sets.map(planSetBody),
    sets: exercise.sets.map(planSetBody),
  }));
}
