import { z } from "zod";
import { MEASUREMENT_KINDS } from "./measurement-types";
import { dateSchema } from "./schemas";
import { notesSchema } from "./set-schemas";

export const measurementKindSchema = z.enum(MEASUREMENT_KINDS);

/** A tape-measure value in cm; 1..500 covers every body part and rejects a stray kg or mm. */
const measurementValueSchema = z.number().min(1).max(500);

export const measurementCreateSchema = z.strictObject({
  measured_on: dateSchema,
  kind: measurementKindSchema,
  value_cm: measurementValueSchema,
  notes: notesSchema.optional(),
});

export const measurementPatchSchema = z.strictObject({
  measured_on: dateSchema.optional(),
  kind: measurementKindSchema.optional(),
  value_cm: measurementValueSchema.optional(),
  notes: notesSchema.optional(),
});

export const measurementRowSchema = z.object({
  id: z.string(),
  measured_on: z.string(),
  kind: measurementKindSchema,
  value_cm: z.number(),
  notes: z.string().nullable(),
  created_at: z.string(),
});

export const measurementPointRowSchema = measurementRowSchema.omit({
  created_at: true,
  kind: true,
});

export const measurementListQuerySchema = z.object({
  limit: z.coerce.number().int().min(1).max(100).default(20),
  kind: measurementKindSchema.optional(),
});

export const measurementTrendQuerySchema = z.object({
  kind: measurementKindSchema,
  weeks: z.coerce.number().int().min(1).max(104).default(26),
});
