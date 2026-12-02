import { z } from "zod";

export const tokenNameSchema = z.string().trim().min(1).max(80);

export const tokenCreateSchema = z.object({ name: tokenNameSchema });

export const loginClientSchema = z.enum(["web", "ios"]);

export const loginTransactionRowSchema = z.object({
  provider_id: z.string(),
  nonce: z.string(),
  code_verifier: z.string(),
  client: loginClientSchema,
});

export const identityRowSchema = z.object({
  user_id: z.string(),
  email: z.string().nullable(),
});

export const sessionRowSchema = z.object({
  token_hash: z.string(),
  user_id: z.string(),
  expires_at: z.string(),
});

export const apiTokenRowSchema = z.object({
  token_hash: z.string(),
  user_id: z.string(),
  name: z.string(),
  created_at: z.string(),
  last_used_at: z.string().nullable(),
  revoked_at: z.string().nullable(),
});

export const dateSchema = z.iso.date();
export const notesSchema = z.string().max(2000).nullable();
export const repsSchema = z.number().int().min(1).max(100);
export const liftSchema = z.number().min(0).max(500);
const kindSchema = z.enum(["strength", "bike", "cardio"]);
const sessionTypeSchema = z.enum(["strength", "bike"]);
export const durationSchema = z.number().int().min(1).max(36_000);
export const distanceSchema = z.number().int().min(0).max(100_000);
export const levelSchema = z.number().int().min(0).max(50);
export const exerciseIdSchema = z.string().trim().min(1).max(80);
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

/** Which fields a set needs depends on the exercise kind; src/domain/set-kind.ts checks that after the lookup. */
export const setCreateSchema = z.strictObject({
  reps: repsSchema.optional(),
  weight_kg: liftSchema.optional(),
  duration_s: durationSchema.optional(),
  distance_m: distanceSchema.nullable().optional(),
  level: levelSchema.nullable().optional(),
});

/** Every field is optional on create too, so a patch has the same shape. */
export const setPatchSchema = setCreateSchema;

export const entryCreateSchema = z
  .strictObject({
    exercise_id: exerciseIdSchema,
    notes: notesSchema.optional(),
    sets: z.array(setCreateSchema.readonly()).max(100).default([]).readonly(),
  })
  .readonly();

export const entryPatchSchema = z.strictObject({
  exercise_id: exerciseIdSchema.optional(),
  notes: notesSchema.optional(),
  position: z.number().int().min(1).max(1000).optional(),
});

const sessionCreateCommon = {
  client_request_id: z.string().trim().min(1).max(200).optional(),
  performed_on: dateSchema,
  notes: notesSchema.optional(),
};

// Strict objects turn bike fields on a strength body, and exercises on a bike body, into 400s.
export const sessionCreateSchema = z
  .discriminatedUnion("type", [
    z.strictObject({
      ...sessionCreateCommon,
      type: z.literal("strength"),
      exercises: z.array(entryCreateSchema).max(50).default([]).readonly(),
    }),
    z.strictObject({
      ...sessionCreateCommon,
      type: z.literal("bike"),
      duration_min: z.number().int().min(1).max(600),
      distance_km: z.number().min(0).max(500).nullable().optional(),
      kcal: z.number().int().min(0).max(10_000).nullable().optional(),
    }),
  ])
  .readonly();

export const sessionPatchSchema = z.strictObject({
  performed_on: dateSchema.optional(),
  notes: notesSchema.optional(),
  duration_min: z.number().int().min(1).max(600).optional(),
  distance_km: z.number().min(0).max(500).nullable().optional(),
  kcal: z.number().int().min(0).max(10_000).nullable().optional(),
});

export const sessionListQuerySchema = z.object({
  limit: z.coerce.number().int().min(1).max(100).default(20),
  type: sessionTypeSchema.optional(),
  before: dateSchema.optional(),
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
});

const trainingRowCommon = {
  id: z.string(),
  client_request_id: z.string().nullable(),
  performed_on: z.string(),
  notes: z.string().nullable(),
  created_at: z.string(),
  updated_at: z.string(),
};

export const trainingSessionRowSchema = z.discriminatedUnion("type", [
  z.object({ ...trainingRowCommon, type: z.literal("strength") }),
  z.object({
    ...trainingRowCommon,
    type: z.literal("bike"),
    duration_min: z.number(),
    distance_km: z.number().nullable(),
    kcal: z.number().nullable(),
  }),
]);

export const entryRowSchema = z.object({
  id: z.string(),
  session_id: z.string(),
  exercise_id: z.string(),
  position: z.number(),
  notes: z.string().nullable(),
});

export const namedEntryRowSchema = entryRowSchema.extend({
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
});

export const setRowSchema = z.object({
  id: z.string(),
  session_exercise_id: z.string(),
  set_number: z.number(),
  reps: z.number(),
  weight_kg: z.number(),
  duration_s: z.number().nullable(),
  distance_m: z.number().nullable(),
  level: z.number().nullable(),
});

export const setKindRowSchema = z.object({ kind: kindSchema });

const bodyweightKgSchema = z.number().min(30).max(300);

export const bodyweightCreateSchema = z.strictObject({
  measured_on: dateSchema,
  weight_kg: bodyweightKgSchema,
  notes: notesSchema.optional(),
});

export const bodyweightPatchSchema = z.strictObject({
  measured_on: dateSchema.optional(),
  weight_kg: bodyweightKgSchema.optional(),
  notes: notesSchema.optional(),
});

export const listQuerySchema = z.object({
  limit: z.coerce.number().int().min(1).max(100).default(20),
});

export const trendQuerySchema = z.object({
  weeks: z.coerce.number().int().min(1).max(104).default(26),
});

const weeklyTargetSchema = z.number().int().min(1).max(14);

export const weeksQuerySchema = z.object({
  weeks: z.coerce.number().int().min(1).max(52).default(8),
  target: z.coerce.number().pipe(weeklyTargetSchema).optional(),
});

export const profilePatchSchema = z.strictObject({
  display_name: z.string().trim().min(1).max(80).optional(),
  height_cm: z.number().int().min(100).max(250).nullable().optional(),
  weekly_strength_target: weeklyTargetSchema.optional(),
});

export const accountDeleteSchema = z.object({ email: z.string().trim().min(1).max(320) });

export const bodyweightRowSchema = z.object({
  id: z.string(),
  measured_on: z.string(),
  weight_kg: z.number(),
  notes: z.string().nullable(),
  created_at: z.string(),
});

export const profileRowSchema = z.object({
  display_name: z.string(),
  height_cm: z.number().nullable(),
  weekly_strength_target: z.number(),
  latest_measured_on: z.string().nullable(),
  latest_weight_kg: z.number().nullable(),
});

export const userRowSchema = z.object({
  id: z.string(),
  email: z.string(),
  created_at: z.string(),
});

export const identityExportRowSchema = z.object({
  issuer: z.string(),
  subject: z.string(),
  email: z.string().nullable(),
});

export const setSnapshotRowSchema = z.object({
  session_id: z.string(),
  performed_on: z.string(),
  set_number: z.number(),
  reps: z.number(),
  weight_kg: z.number(),
});

export const historyEntryRowSchema = z.object({
  id: z.string(),
  session_id: z.string(),
  performed_on: z.string(),
});

export const dayCountRowSchema = z.object({
  performed_on: z.string(),
  type: sessionTypeSchema,
  n: z.number(),
});

export function zodIssues(
  issues: readonly {
    readonly path: readonly (string | number | symbol)[];
    readonly message: string;
  }[],
): { path: string; message: string }[] {
  return issues.map((issue) => ({ path: issue.path.join("."), message: issue.message }));
}
