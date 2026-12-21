import { z } from "zod";
import { dateSchema } from "./schemas";
import {
  distanceSchema,
  durationSchema,
  exerciseEquipmentSchema,
  exerciseIdSchema,
  levelSchema,
  liftSchema,
  measureSchema,
  notesSchema,
  repsSchema,
  supersetSchema,
} from "./set-schemas";

const planStatusSchema = z.enum(["planned", "done", "skipped"]);
const planTitleSchema = z.string().trim().min(1).max(120);

export const planSetCreateSchema = z
  .strictObject({
    reps: repsSchema.optional(),
    weight_kg: liftSchema.nullable().optional(),
    rest_seconds: z.number().int().min(0).max(900).optional(),
    duration_s: durationSchema.optional(),
    distance_m: distanceSchema.nullable().optional(),
    level: levelSchema.nullable().optional(),
  })
  .readonly();

export const planExerciseCreateSchema = z
  .strictObject({
    exercise_id: exerciseIdSchema,
    notes: notesSchema.optional(),
    superset: supersetSchema.nullable().optional(),
    /** No default: PATCH /api/templates/:id tells a missing key (old app) from an empty list. */
    warmup_sets: z.array(planSetCreateSchema).max(10).readonly().optional(),
    sets: z.array(planSetCreateSchema).min(1).max(20).readonly(),
  })
  .readonly();

export const planCreateSchema = z
  .strictObject({
    client_request_id: z.string().trim().min(1).max(200).optional(),
    planned_on: dateSchema,
    title: planTitleSchema,
    notes: notesSchema.optional(),
    exercises: z.array(planExerciseCreateSchema).min(1).max(30).readonly(),
  })
  .readonly();

export const planPatchSchema = z.strictObject({
  planned_on: dateSchema.optional(),
  title: planTitleSchema.optional(),
  notes: notesSchema.optional(),
  status: planStatusSchema.optional(),
  session_id: z.string().min(1).max(80).nullable().optional(),
  /**
   * With status done: the exercises this workout swapped out (issue #276). The program leaves
   * their progression alone instead of counting a partial target as missed. Not stored.
   */
  swapped_exercise_ids: z.array(z.string().min(1).max(80)).max(30).readonly().optional(),
  /** Optimistic concurrency (ADR-042): the plan's updated_at the client last read. */
  expected_updated_at: z.string().min(1).max(60).optional(),
  /** Replaces the plan's exercises before start (ADR-042). */
  exercises: z.array(planExerciseCreateSchema).min(1).max(30).readonly().optional(),
});

export const planListQuerySchema = z.object({
  from: dateSchema.optional(),
  to: dateSchema.optional(),
});

export type PlanCreate = z.infer<typeof planCreateSchema>;

export type PlanListQuery = z.infer<typeof planListQuerySchema>;

export const coachPatchSchema = planPatchSchema.pick({
  planned_on: true,
  title: true,
  notes: true,
});

export type CoachPatch = z.infer<typeof coachPatchSchema>;

/** The web trainer editor's full payload: everything a plan can edit before it starts. */
export const coachPlanEditSchema = planPatchSchema
  .pick({
    title: true,
    planned_on: true,
    notes: true,
    exercises: true,
    expected_updated_at: true,
  })
  .required({ title: true, planned_on: true, exercises: true });

export type CoachPlanEdit = z.infer<typeof coachPlanEditSchema>;

const storedWeekdaySchema = z.literal([1, 2, 3, 4, 5, 6, 7]).nullable();

export const planRowSchema = z.object({
  created_by_user_id: z.string().nullable(),
  created_by_name: z.string().nullable(),
  id: z.string(),
  client_request_id: z.string().nullable(),
  planned_on: z.string(),
  title: z.string(),
  notes: z.string().nullable(),
  status: planStatusSchema,
  session_id: z.string().nullable(),
  created_at: z.string(),
  updated_at: z.string(),
  program_run_id: z.string().nullable(),
  program_session: z.number().nullable(),
  origin_on: z.string().nullable(),
  origin_weekday: storedWeekdaySchema,
  edited_at: z.string().nullable(),
  started_at: z.string().nullable(),
  cancelled_at: z.string().nullable(),
  routine_template_id: z.string().nullable(),
});

export const planExerciseRowSchema = z.object({
  id: z.string(),
  plan_id: z.string(),
  exercise_id: z.string(),
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
  exercise_display_name: z.string(),
  exercise_measure: measureSchema,
  exercise_equipment: exerciseEquipmentSchema.nullable(),
  position: z.number(),
  notes: z.string().nullable(),
  superset: z.number().nullable(),
});

export const planSetRowSchema = z.object({
  id: z.string(),
  plan_exercise_id: z.string(),
  set_number: z.number(),
  reps: z.number(),
  weight_kg: z.number().nullable(),
  rest_seconds: z.number(),
  duration_s: z.number().nullable(),
  distance_m: z.number().nullable(),
  level: z.number().nullable(),
  warmup: z.number().transform((value) => value === 1),
});

export type PlanPatch = z.infer<typeof planPatchSchema>;

/** Optional body of POST /api/plans/{id}/cancel (ADR-042): the start lock the client saw. */
export const cancelPlanSchema = z
  .strictObject({ expected_started_at: z.string().min(1).max(60).nullable().optional() })
  .readonly();
