import { z } from "zod";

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
  exercise_id: z.string(),
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
  muscle_group: z.string(),
});
