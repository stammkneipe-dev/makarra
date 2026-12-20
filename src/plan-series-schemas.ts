import { z } from "zod";
import { planExerciseCreateSchema } from "./plan-schemas";
import { dateSchema } from "./schemas";
import { weekdaysSchema } from "./template-schemas";

const seriesIdSchema = z.string().min(1).max(80);
const weekStartSchema = dateSchema.optional();
const skipPlanIdsSchema = z.array(seriesIdSchema).max(30).readonly().optional();

export const seriesSourceSchema = z
  .discriminatedUnion("kind", [
    z.strictObject({ kind: z.literal("routine"), template_id: seriesIdSchema }),
    z.strictObject({ kind: z.literal("program"), program_run_id: seriesIdSchema }),
  ])
  .readonly();

export const seriesChangeSchema = z
  .discriminatedUnion("kind", [
    z.strictObject({ kind: z.literal("weekdays"), weekdays: weekdaysSchema }),
    z.strictObject({
      kind: z.literal("exercises"),
      plan_id: seriesIdSchema,
      exercises: z.array(planExerciseCreateSchema).min(1).max(30).readonly(),
    }),
  ])
  .readonly();

export const seriesPreviewSchema = z
  .strictObject({
    source: seriesSourceSchema,
    change: seriesChangeSchema,
    week_start: weekStartSchema,
    skip_plan_ids: skipPlanIdsSchema,
  })
  .readonly();

export const seriesApplySchema = z
  .strictObject({
    source: seriesSourceSchema,
    change: seriesChangeSchema,
    week_start: weekStartSchema,
    skip_plan_ids: skipPlanIdsSchema,
    revision: z.string().min(1).max(128),
  })
  .readonly();

export type SeriesSourceBody = z.infer<typeof seriesSourceSchema>;

export type SeriesChangeBody = z.infer<typeof seriesChangeSchema>;

export type SeriesPreviewBody = z.infer<typeof seriesPreviewSchema>;

export type SeriesApplyBody = z.infer<typeof seriesApplySchema>;
