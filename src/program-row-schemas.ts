import { z } from "zod";
import type { ProgramWarmupSet, ProgressionRule, RunWorkout } from "./program-types";
import { equipmentSchema, experienceSchema, progressionRuleSchema } from "./program-schemas";
import { exerciseEquipmentSchema } from "./set-schemas";
import { weekdaysFromColumn } from "./template-schemas";

const NO_RULE: ProgressionRule = { kind: "none" };

// Runs started before 0014 have no supersets; they read as no groups.
const runWorkoutsSchema = z.array(
  z.object({
    title: z.string(),
    exercise_ids: z.array(z.string()),
    supersets: z.array(z.number().nullable()).default([]),
  }),
);

/** A broken rule reads as none, so a bad row never blocks a run. */
export function ruleFromColumn(column: string): ProgressionRule {
  try {
    const parsed = progressionRuleSchema.safeParse(JSON.parse(column));

    if (parsed.success) return parsed.data;
  } catch (error) {
    console.warn("broken progression rule", column, error);

    return NO_RULE;
  }

  console.warn("broken progression rule", column);

  return NO_RULE;
}

/** A broken workouts copy reads as no workouts and is logged. */
export function workoutsFromColumn(column: string): RunWorkout[] {
  try {
    const parsed = runWorkoutsSchema.safeParse(JSON.parse(column));

    if (parsed.success) return parsed.data;
  } catch (error) {
    console.warn("broken run workouts", column, error);

    return [];
  }

  console.warn("broken run workouts", column);

  return [];
}

const storedWarmupsSchema = z.array(
  z.object({ reps: z.number(), weight_kg: z.number().nullable(), rest_seconds: z.number() }),
);

/** A broken warm-up list reads as none and is logged. */
export function warmupsFromColumn(column: string): ProgramWarmupSet[] {
  try {
    const parsed = storedWarmupsSchema.safeParse(JSON.parse(column));

    if (parsed.success) return parsed.data;
  } catch (error) {
    console.warn("broken warm-up sets", column, error);

    return [];
  }

  console.warn("broken warm-up sets", column);

  return [];
}

const flag = z.number().transform((value) => value === 1);

export const programRowSchema = z.object({
  id: z.string(),
  user_id: z.string().nullable(),
  client_request_id: z.string().nullable(),
  title: z.string(),
  description: z.string().nullable(),
  display_title: z.string(),
  display_description: z.string().nullable(),
  experience: experienceSchema,
  equipment: equipmentSchema,
  sessions_per_week: z.number(),
  weeks: z.number(),
  deload_week: z.number().nullable(),
  deload_load_percent: z.number(),
  next_program_id: z.string().nullable(),
  created_at: z.string(),
  updated_at: z.string(),
});

export const programWorkoutRowSchema = z.object({
  id: z.string(),
  program_id: z.string(),
  position: z.number(),
  title: z.string(),
  display_title: z.string(),
});

const targetColumns = {
  exercise_id: z.string(),
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
  exercise_display_name: z.string(),
  sets: z.number(),
  reps: z.number(),
  rest_seconds: z.number(),
  duration_s: z.number().nullable(),
  distance_m: z.number().nullable(),
  level: z.number().nullable(),
  main: flag,
  progression: z.string().transform(ruleFromColumn),
  warmup_sets: z.string().transform(warmupsFromColumn),
};

export const programExerciseRowSchema = z.object({
  id: z.string(),
  exercise_equipment: exerciseEquipmentSchema.nullable(),
  suggested_weight_kg: z.number().nullable(),
  workout_id: z.string(),
  position: z.number(),
  notes: z.string().nullable(),
  superset: z.number().nullable(),
  ...targetColumns,
});

export const runRowSchema = z.object({
  id: z.string(),
  client_request_id: z.string().nullable(),
  program_id: z.string().nullable(),
  title: z.string(),
  workouts: z.string().transform(workoutsFromColumn),
  sessions_per_week: z.number(),
  weeks: z.number(),
  deload_week: z.number().nullable(),
  deload_load_percent: z.number(),
  weekdays: z.string().transform(weekdaysFromColumn),
  progressive: flag,
  status: z.enum(["active", "completed", "ended"]),
  sessions_done: z.number(),
  started_on: z.string(),
  finished_on: z.string().nullable(),
  dismissed_at: z.string().nullable(),
  created_at: z.string(),
  updated_at: z.string(),
});

export const runExerciseRowSchema = z.object({
  run_id: z.string(),
  ...targetColumns,
  start_weight_kg: z.number().nullable(),
  weight_kg: z.number().nullable(),
  last_lifted_kg: z.number().nullable(),
  fail_streak: z.number(),
});

export const runSessionRowSchema = z.object({
  run_id: z.string(),
  number: z.number(),
  volume_kg: z.number(),
});

export const runDayRowSchema = z.object({ run_id: z.string(), planned_on: z.string() });

export const openPlanRowSchema = z.object({
  id: z.string(),
  program_run_id: z.string(),
  planned_on: z.string(),
  program_session: z.number().nullable(),
  started_at: z.string().nullable(),
  edited_at: z.string().nullable(),
});

export const activeRunRowSchema = z.object({ id: z.string(), user_id: z.string() });
