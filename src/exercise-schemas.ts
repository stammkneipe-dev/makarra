import { z } from "zod";
import { musclesFromColumn } from "./muscle-schemas";
import { exerciseIdSchema, kindSchema } from "./set-schemas";

const exerciseNameSchema = z.string().trim().min(1).max(80);
const muscleGroupSchema = z.string().trim().min(1).max(40);

const videoUrlSchema = z
  .url({ protocol: /^https$/u })
  .max(500)
  .nullable();

export const exerciseCreateSchema = z.strictObject({
  id: exerciseIdSchema.optional(),
  name: exerciseNameSchema,
  muscle_group: muscleGroupSchema,
  kind: kindSchema,
  video_url: videoUrlSchema.optional(),
});

export const exercisePatchSchema = z.strictObject({
  name: exerciseNameSchema.optional(),
  muscle_group: muscleGroupSchema.optional(),
  video_url: videoUrlSchema.optional(),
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
});
