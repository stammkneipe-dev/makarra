import { z } from "zod";
import { musclesFromColumn } from "./muscle-schemas";

export const progressionQuerySchema = z.object({
  weeks: z.coerce.number().int().min(1).max(52).default(8),
});

export const windowSetRowSchema = z.object({
  session_id: z.string(),
  performed_on: z.string(),
  created_at: z.string(),
  set_number: z.number(),
  reps: z.number(),
  weight_kg: z.number(),
  duration_s: z.number().nullable(),
  exercise_id: z.string(),
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
  exercise_display_name: z.string(),
  muscle_group: z.string(),
});

export const volumeSetRowSchema = z.object({
  performed_on: z.string(),
  reps: z.number(),
  weight_kg: z.number(),
  duration_s: z.number().nullable(),
  muscles: z.string().transform(musclesFromColumn),
  muscle_group: z.string(),
});
