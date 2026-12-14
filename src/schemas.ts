import { z } from "zod";
import { entryCreateSchema, notesSchema, supersetSchema } from "./set-schemas";

export { exerciseCreateSchema, exercisePatchSchema, exerciseRowSchema } from "./exercise-schemas";

export const tokenNameSchema = z.string().trim().min(1).max(80);

export const tokenCreateSchema = z.object({ name: tokenNameSchema });

export const loginClientSchema = z.enum(["web", "ios", "android"]);

/** The clients that finish a login with a handoff code instead of a session cookie. */
export const appClientSchema = z.enum(["ios", "android"]);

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
const sessionTypeSchema = z.enum(["strength", "bike", "swim"]);

const sessionCreateCommon = {
  client_request_id: z.string().trim().min(1).max(200).optional(),
  performed_on: dateSchema,
  notes: notesSchema.optional(),
};

const durationMinSchema = z.number().int().min(1).max(600);
const kcalSchema = z.number().int().min(0).max(10_000).nullable().optional();
const swimDistanceSchema = z.number().int().min(0).max(100_000).nullable().optional();

/** The lap length of a pool; null is open water or unknown (ADR-017). */
const poolLengthSchema = z.number().int().min(10).max(100).nullable().optional();

// Strict objects turn bike or swim fields on another type, and exercises on a ride, into 400s.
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
      duration_min: durationMinSchema,
      distance_km: z.number().min(0).max(500).nullable().optional(),
      kcal: kcalSchema,
    }),
    z.strictObject({
      ...sessionCreateCommon,
      type: z.literal("swim"),
      duration_min: durationMinSchema,
      distance_m: swimDistanceSchema,
      pool_length_m: poolLengthSchema,
      kcal: kcalSchema,
    }),
  ])
  .readonly();

/** One entry of a strength session in its new place; superset omitted keeps the number, null clears it. */
const entryOrderSchema = z.strictObject({
  id: z.string().min(1).max(80),
  superset: supersetSchema.nullable().optional(),
});

export const sessionPatchSchema = z.strictObject({
  performed_on: dateSchema.optional(),
  notes: notesSchema.optional(),
  /** Every entry of a strength session once, in the new order; positions follow from 1 (issue #92). */
  exercise_order: z.array(entryOrderSchema).min(1).max(50).readonly().optional(),
  duration_min: durationMinSchema.optional(),
  distance_km: z.number().min(0).max(500).nullable().optional(),
  distance_m: swimDistanceSchema,
  pool_length_m: poolLengthSchema,
  kcal: kcalSchema,
});

/** The MCP log_swim body: a swim session without its type tag. */
export const swimCreateSchema = z.strictObject({
  ...sessionCreateCommon,
  duration_min: durationMinSchema,
  distance_m: swimDistanceSchema,
  pool_length_m: poolLengthSchema,
  kcal: kcalSchema,
});

export const sessionListQuerySchema = z.object({
  limit: z.coerce.number().int().min(1).max(100).default(20),
  type: sessionTypeSchema.optional(),
  before: dateSchema.optional(),
  /** Mixed lists leave swim sessions out unless the client knows them (ADR-017). */
  include: z.literal("swim").optional(),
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
  z.object({
    ...trainingRowCommon,
    type: z.literal("swim"),
    duration_min: z.number(),
    distance_m: z.number().nullable(),
    pool_length_m: z.number().nullable(),
    kcal: z.number().nullable(),
  }),
]);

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

/** One plate denomination in kg (ADR-029). */
export const plateKgSchema = z.union([
  z.literal(25),
  z.literal(20),
  z.literal(15),
  z.literal(10),
  z.literal(5),
  z.literal(2.5),
  z.literal(1.25),
]);

/** Enabled plates, stored canonical: known values only, deduplicated, largest first. */
export const enabledPlatesSchema = z
  .array(plateKgSchema)
  .max(7)
  .transform((values) =>
    [25, 20, 15, 10, 5, 2.5, 1.25].filter((plate) =>
      values.some((value) => value === plate),
    ),
  );

export const plateColorKeySchema = z.enum([
  "red",
  "blue",
  "yellow",
  "green",
  "white",
  "black",
  "silver",
  "orange",
  "purple",
]);

const plateColorDenoms = ["25", "20", "15", "10", "5", "2.5", "1.25"] as const;

/**
 * Color overrides by plate denomination (ADR-029). Unknown denominations or color
 * keys are dropped, so a key a newer client invented reads back as the standard
 * color instead of failing an older server or app.
 */
export const plateColorsSchema = z
  .record(z.string(), z.string())
  .transform((record) => {
    const colors: Partial<Record<string, z.infer<typeof plateColorKeySchema>>> = {};

    for (const denom of plateColorDenoms) {
      const value = record[denom];
      const parsed = plateColorKeySchema.safeParse(value);

      if (parsed.success) colors[denom] = parsed.data;
    }

    return colors;
  });

export const barWeightSchema = z
  .number()
  .min(0)
  .max(50)
  .refine((value) => Math.round(value * 100) % 50 === 0, {
    message: "bar_weight_kg must be a multiple of 0.5",
  });

export const profilePatchSchema = z.strictObject({
  display_name: z.string().trim().min(1).max(80).optional(),
  height_cm: z.number().int().min(100).max(250).nullable().optional(),
  weekly_strength_target: weeklyTargetSchema.optional(),
  bar_weight_kg: barWeightSchema.optional(),
  enabled_plates_kg: enabledPlatesSchema.optional(),
  plate_colors: plateColorsSchema.optional(),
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
  bar_weight_kg: z.number(),
  enabled_plates_kg: z.string(),
  plate_colors: z.string(),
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
  duration_s: z.number().nullable(),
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
  minutes: z.number(),
  distance_m: z.number(),
});

export function zodIssues(
  issues: readonly {
    readonly path: readonly (string | number | symbol)[];
    readonly message: string;
  }[],
): { path: string; message: string }[] {
  return issues.map((issue) => ({ path: issue.path.join("."), message: issue.message }));
}
