import { z } from "zod";
import { EXERCISE_EQUIPMENT } from "./domain/own-exercise";

export const notesSchema = z.string().max(2000).nullable();
export const repsSchema = z.number().int().min(1).max(100);
export const liftSchema = z.number().min(0).max(500);
export const kindSchema = z.enum(["strength", "bike", "cardio"]);
export const measureSchema = z.enum(["reps", "time"]);
export const exerciseEquipmentSchema = z.enum(EXERCISE_EQUIPMENT);
export const durationSchema = z.number().int().min(1).max(36_000);
export const distanceSchema = z.number().int().min(0).max(100_000);
export const levelSchema = z.number().int().min(0).max(50);
export const exerciseIdSchema = z.string().trim().min(1).max(80);

/** Same number on adjacent strength entries: one superset (ADR-012). */
export const supersetSchema = z.number().int().min(1).max(15);

/** Set types (issue #288); a new value is additive, old apps read unknown ones as normal. */
export const SET_TYPES = ["normal", "drop", "failure", "rest_pause"] as const;

export const setTypeSchema = z.enum(SET_TYPES);
export const rpeSchema = z.number().min(1).max(10).multipleOf(0.5);
export const rirSchema = z.number().int().min(0).max(10);

/**
 * A set inside an array. Which fields it needs depends on the exercise kind; src/domain/set-kind.ts
 * checks that after the lookup. It has no warmup key: the array (sets or warmup_sets) decides the role.
 */
export const setBodySchema = z.strictObject({
  reps: repsSchema.optional(),
  weight_kg: liftSchema.optional(),
  duration_s: durationSchema.optional(),
  distance_m: distanceSchema.nullable().optional(),
  level: levelSchema.nullable().optional(),
  /** Omitted is `normal`; null is not a set type. */
  set_type: setTypeSchema.optional(),
  /** null clears a recorded rating on PATCH. */
  rpe: rpeSchema.nullable().optional(),
  rir: rirSchema.nullable().optional(),
});

/** POST /api/session-exercises/:id/sets; warmup true appends a warm-up set. */
export const setCreateSchema = setBodySchema.extend({ warmup: z.boolean().optional() });

/** Every field is optional on create too, so a patch has the same shape; omitted warmup keeps the role. */
export const setPatchSchema = setCreateSchema;

export type SetPatch = z.infer<typeof setPatchSchema>;

export const entryCreateSchema = z
  .strictObject({
    exercise_id: exerciseIdSchema,
    notes: notesSchema.optional(),
    superset: supersetSchema.nullable().optional(),
    warmup_sets: z.array(setBodySchema.readonly()).max(10).optional().readonly(),
    sets: z.array(setBodySchema.readonly()).max(100).default([]).readonly(),
  })
  .readonly();

export const entryPatchSchema = z.strictObject({
  exercise_id: exerciseIdSchema.optional(),
  notes: notesSchema.optional(),
  position: z.number().int().min(1).max(1000).optional(),
  /** null leaves the group; omitted keeps it. */
  superset: supersetSchema.nullable().optional(),
});

export const entryRowSchema = z.object({
  id: z.string(),
  session_id: z.string(),
  exercise_id: z.string(),
  position: z.number(),
  notes: z.string().nullable(),
  superset: z.number().nullable(),
});

export const namedEntryRowSchema = entryRowSchema.extend({
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
  exercise_display_name: z.string(),
  exercise_measure: measureSchema,
  exercise_equipment: exerciseEquipmentSchema.nullable(),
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
  warmup: z.number().transform((value) => value === 1),
  set_type: setTypeSchema,
  rpe: z.number().nullable(),
  rir: z.number().nullable(),
});

export const setKindRowSchema = z.object({ kind: kindSchema, measure: measureSchema });
