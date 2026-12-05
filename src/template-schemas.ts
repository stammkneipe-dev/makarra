import { z } from "zod";
import { planExerciseCreateSchema } from "./plan-schemas";
import { measureSchema, notesSchema } from "./set-schemas";
import type { Weekday } from "./types";

const templateTitleSchema = z.string().trim().min(1).max(120);
const templateWeightsSchema = z.enum(["progressive", "fixed"]);
const weekdaySchema = z.literal([1, 2, 3, 4, 5, 6, 7]);

/** Sorted and without duplicates, so a routine has one plan per weekday. */
export const weekdaysSchema = z
  .array(weekdaySchema)
  .max(7)
  .readonly()
  .transform((days): readonly Weekday[] =>
    [...new Set(days)].toSorted((left, right) => left - right),
  );

/** Same exercises and target sets as a plan, cardio intervals included; set-kind checks them by exercise kind. */
const templateExercisesSchema = z.array(planExerciseCreateSchema).min(1).max(30).readonly();

export const templateCreateSchema = z
  .strictObject({
    client_request_id: z.string().trim().min(1).max(200).optional(),
    title: templateTitleSchema,
    notes: notesSchema.optional(),
    weekdays: weekdaysSchema.optional(),
    weights: templateWeightsSchema.optional(),
    paused: z.boolean().optional(),
    exercises: templateExercisesSchema,
  })
  .readonly();

export const templatePatchSchema = z
  .strictObject({
    title: templateTitleSchema.optional(),
    notes: notesSchema.optional(),
    weekdays: weekdaysSchema.optional(),
    weights: templateWeightsSchema.optional(),
    paused: z.boolean().optional(),
    exercises: templateExercisesSchema.optional(),
  })
  .readonly();

export const templateFromSessionSchema = z.strictObject({ title: templateTitleSchema }).readonly();

/** A D1 TEXT column with a JSON weekday array. A broken value reads as no routine. */
export function weekdaysFromColumn(column: string): z.infer<typeof weekdaysSchema> {
  try {
    const parsed = weekdaysSchema.safeParse(JSON.parse(column));

    return parsed.success ? parsed.data : [];
  } catch {
    return [];
  }
}

export const templateRowSchema = z.object({
  id: z.string(),
  client_request_id: z.string().nullable(),
  title: z.string(),
  notes: z.string().nullable(),
  weekdays: z.string().transform(weekdaysFromColumn),
  weights: templateWeightsSchema,
  paused: z.number().transform((value) => value === 1),
  created_at: z.string(),
  updated_at: z.string(),
});

export const templateExerciseRowSchema = z.object({
  id: z.string(),
  template_id: z.string(),
  exercise_id: z.string(),
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
  exercise_display_name: z.string(),
  exercise_measure: measureSchema,
  position: z.number(),
  notes: z.string().nullable(),
  superset: z.number().nullable(),
});

export const templateSetRowSchema = z.object({
  id: z.string(),
  template_exercise_id: z.string(),
  set_number: z.number(),
  reps: z.number(),
  weight_kg: z.number().nullable(),
  rest_seconds: z.number(),
  duration_s: z.number().nullable(),
  distance_m: z.number().nullable(),
  level: z.number().nullable(),
  warmup: z.number().transform((value) => value === 1),
});

export const routineRunRowSchema = z.object({ template_id: z.string(), planned_on: z.string() });

export const lastWeightRowSchema = z.object({ exercise_id: z.string(), weight_kg: z.number() });

export const routineUserRowSchema = z.object({ user_id: z.string() });
