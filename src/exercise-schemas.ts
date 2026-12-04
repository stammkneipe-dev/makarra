import { z } from "zod";
import { EXERCISE_EQUIPMENT, MUSCLE_GROUPS } from "./domain/own-exercise";
import { musclesFromColumn } from "./muscle-schemas";
import { exerciseIdSchema, kindSchema, measureSchema } from "./set-schemas";

const exerciseNameSchema = z.string().trim().min(1).max(80);
export const muscleGroupSchema = z.enum(MUSCLE_GROUPS);
export const exerciseEquipmentSchema = z.enum(EXERCISE_EQUIPMENT);

// The muscle id is checked by resolveMuscles through isMuscle, so MUSCLES keeps one owner.
const musclesInputSchema = z
  .array(
    z
      .strictObject({
        muscle: z.string().trim().min(1).max(20),
        role: z.enum(["primary", "secondary"]),
      })
      .readonly(),
  )
  .max(4)
  .readonly();

/** "" is stored as null. */
const exerciseNotesSchema = z.string().trim().max(500).nullable();

const videoUrlSchema = z
  .url({ protocol: /^https$/u })
  .max(500)
  .nullable();

const ownExerciseFields = {
  name: exerciseNameSchema,
  muscles: musclesInputSchema.optional(),
  muscle_group: muscleGroupSchema.optional(),
  equipment: exerciseEquipmentSchema.nullable().optional(),
  notes: exerciseNotesSchema.optional(),
  measure: measureSchema
    .optional()
    .describe("Strength only: time for holds like a plank, counted in seconds; default reps"),
};

export const exerciseCreateSchema = z
  .strictObject({
    ...ownExerciseFields,
    id: exerciseIdSchema.optional(),
    kind: kindSchema,
    video_url: videoUrlSchema.optional(),
  })
  .readonly();

/** MCP create_exercise: the REST body without id, video_url, and bike (ADR-008). */
export const mcpExerciseCreateSchema = z
  .strictObject({
    ...ownExerciseFields,
    name: exerciseNameSchema.describe("As the user calls it; German is fine"),
    kind: z.enum(["strength", "cardio"]),
  })
  .readonly();

export type ExerciseCreate = z.infer<typeof exerciseCreateSchema>;

export const exercisePatchSchema = z
  .strictObject({
    name: exerciseNameSchema.optional(),
    muscles: musclesInputSchema.optional(),
    muscle_group: muscleGroupSchema.optional(),
    equipment: exerciseEquipmentSchema.nullable().optional(),
    notes: exerciseNotesSchema.optional(),
    measure: measureSchema.optional(),
    video_url: videoUrlSchema.optional(),
    archived: z.boolean().optional(),
  })
  .readonly();

export type ExercisePatch = z.infer<typeof exercisePatchSchema>;

export const exerciseListQuerySchema = z.object({
  include_archived: z.enum(["true", "false"]).default("false"),
});

const stepsSchema = z.array(z.string());

/** A D1 TEXT column that holds a JSON array of steps. A broken value reads as no steps. */
function stepsFromColumn(column: string): readonly string[] {
  try {
    const parsed = stepsSchema.safeParse(JSON.parse(column));

    return parsed.success ? parsed.data : [];
  } catch {
    return [];
  }
}

export const exerciseRowSchema = z.object({
  id: z.string(),
  user_id: z.string().nullable(),
  name: z.string(),
  muscle_group: z.string(),
  kind: kindSchema,
  video_url: z.string().nullable(),
  name_de: z.string().nullable(),
  instructions: z.string().transform(stepsFromColumn),
  instructions_de: z.string().transform(stepsFromColumn),
  image_count: z.number().int().min(0),
  created_at: z.string(),
  muscles: z.string().transform(musclesFromColumn),
  equipment: exerciseEquipmentSchema.nullable(),
  notes: z.string().nullable(),
  archived_at: z.string().nullable(),
  measure: measureSchema,
});

export const exerciseNameRowSchema = z.object({
  id: z.string(),
  user_id: z.string().nullable(),
  name: z.string(),
  name_de: z.string().nullable(),
});
