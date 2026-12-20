import { availableQuerySchema } from "./program-schemas";
import { z } from "zod";
import { WORKOUT_CATEGORIES } from "./domain/workout-catalog";
import type { WorkoutCategory } from "./domain/workout-catalog";
import { dateSchema } from "./schemas";
import { exerciseEquipmentSchema, measureSchema } from "./set-schemas";

const categoryListSchema = z.array(z.string());

/** A broken list reads as none; an id this Worker does not know is dropped. */
export function categoriesFromColumn(column: string): WorkoutCategory[] {
  try {
    const parsed = categoryListSchema.safeParse(JSON.parse(column));

    if (parsed.success)
      return WORKOUT_CATEGORIES.filter((category) => parsed.data.includes(category)).toSorted(
        (a, b) => parsed.data.indexOf(a) - parsed.data.indexOf(b),
      );
  } catch (error) {
    console.warn("broken ready workout categories", column, error);
  }

  return [];
}

export const readyWorkoutRowSchema = z.object({
  id: z.string(),
  title: z.string(),
  description: z.string().nullable(),
  display_title: z.string(),
  display_description: z.string().nullable(),
  categories: z.string().transform(categoriesFromColumn),
});

export const readyWorkoutExerciseRowSchema = z.object({
  id: z.string(),
  workout_id: z.string(),
  exercise_id: z.string(),
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
  exercise_display_name: z.string(),
  exercise_measure: measureSchema,
  exercise_equipment: exerciseEquipmentSchema.nullable(),
  position: z.number(),
  sets: z.number(),
  reps: z.number(),
  rest_seconds: z.number(),
  duration_s: z.number().nullable(),
});

export const readyWorkoutPlanSchema = z
  .strictObject({
    planned_on: dateSchema,
    client_request_id: z.string().trim().min(1).max(200).optional(),
  })
  .readonly();

/** ?available= plus gym=active: leave out workouts the active gym cannot do (ADR-038). */
export const readyWorkoutQuerySchema = availableQuerySchema.extend({
  gym: z.enum(["all", "active"]).default("all"),
});
