import { z } from "zod";
import {
  distanceSchema,
  exerciseEquipmentSchema,
  durationSchema,
  exerciseIdSchema,
  levelSchema,
  liftSchema,
  notesSchema,
  repsSchema,
  supersetSchema,
} from "./set-schemas";
import { weekdaysSchema } from "./template-schemas";

const requestIdSchema = z.string().trim().min(1).max(200);
const titleSchema = z.string().trim().min(1).max(120);
const incrementSchema = z.number().min(0).max(20);
const deloadAfterSchema = z.number().int().min(1).max(10);
const deloadPercentSchema = z.number().int().min(0).max(50);
const ruleRepsSchema = z.number().int().min(1).max(30);

export const progressionRuleSchema = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("none") }),
  z.strictObject({
    kind: z.literal("linear"),
    increment_kg: incrementSchema,
    deload_after: deloadAfterSchema,
    deload_percent: deloadPercentSchema,
  }),
  z
    .strictObject({
      kind: z.literal("double"),
      rep_min: ruleRepsSchema,
      rep_max: ruleRepsSchema,
      increment_kg: incrementSchema,
      deload_after: deloadAfterSchema,
      deload_percent: deloadPercentSchema,
    })
    .refine((rule) => rule.rep_min < rule.rep_max, {
      path: ["rep_max"],
      message: "rep_max must be above rep_min.",
    }),
]);

export const experienceSchema = z.enum(["beginner", "intermediate"]);
export const equipmentSchema = z.enum(["gym", "dumbbells", "home"]);

/** A warm-up target of a program exercise (ADR-009): reps, optional weight and rest. */
export const programWarmupSetSchema = z
  .strictObject({
    reps: repsSchema,
    weight_kg: liftSchema.nullable().optional(),
    rest_seconds: z.number().int().min(0).max(900).optional(),
  })
  .readonly();

/** reps may be left out under a double rule (it starts at rep_min) and on cardio (always 1). */
export const programExerciseCreateSchema = z
  .strictObject({
    exercise_id: exerciseIdSchema,
    sets: z.number().int().min(1).max(20),
    reps: repsSchema.optional(),
    rest_seconds: z.number().int().min(0).max(900).optional(),
    duration_s: durationSchema.optional(),
    distance_m: distanceSchema.nullable().optional(),
    level: levelSchema.nullable().optional(),
    main: z.boolean().optional(),
    progression: progressionRuleSchema.optional(),
    warmup_sets: z.array(programWarmupSetSchema).max(10).readonly().optional(),
    superset: supersetSchema.nullable().optional(),
    notes: notesSchema.optional(),
  })
  .readonly();

export const programWorkoutCreateSchema = z
  .strictObject({
    title: titleSchema,
    template_id: z.string().min(1).max(80).optional(),
    exercises: z.array(programExerciseCreateSchema).min(1).max(20).readonly().optional(),
  })
  .refine((workout) => (workout.template_id === undefined) !== (workout.exercises === undefined), {
    message: "Give exactly one of template_id and exercises.",
  })
  .readonly();

const programFields = {
  title: titleSchema,
  description: z.string().trim().max(2000).nullable().optional(),
  experience: experienceSchema.optional(),
  equipment: equipmentSchema.optional(),
  sessions_per_week: z.number().int().min(1).max(7),
  weeks: z.number().int().min(1).max(26),
  deload_week: z.number().int().min(1).max(26).nullable().optional(),
  deload_load_percent: z.number().int().min(30).max(100).optional(),
  workouts: z.array(programWorkoutCreateSchema).min(1).max(7).readonly(),
};

function deloadFits(program: {
  readonly weeks?: number | undefined;
  readonly deload_week?: number | null | undefined;
}): boolean {
  return (
    program.deload_week === undefined ||
    program.deload_week === null ||
    program.weeks === undefined ||
    program.deload_week <= program.weeks
  );
}

const DELOAD_ISSUE = { path: ["deload_week"], message: "deload_week must be within weeks." };

export const programCreateSchema = z
  .strictObject({ client_request_id: requestIdSchema.optional(), ...programFields })
  .refine(deloadFits, DELOAD_ISSUE)
  .readonly();

/** Same fields, all optional; workouts replaces the list. */
export const programPatchSchema = z
  .strictObject({
    title: programFields.title.optional(),
    description: programFields.description,
    experience: programFields.experience,
    equipment: programFields.equipment,
    sessions_per_week: programFields.sessions_per_week.optional(),
    weeks: programFields.weeks.optional(),
    deload_week: programFields.deload_week,
    deload_load_percent: programFields.deload_load_percent,
    workouts: programFields.workouts.optional(),
  })
  .readonly();

const startWeightSchema = z
  .strictObject({ exercise_id: exerciseIdSchema, weight_kg: liftSchema.nullable() })
  .readonly();

export const programRunCreateSchema = z
  .strictObject({
    client_request_id: requestIdSchema.optional(),
    program_id: z.string().min(1).max(80).optional(),
    repeat_of: z.string().min(1).max(80).optional(),
    weekdays: weekdaysSchema.optional(),
    progressive: z.boolean().optional(),
    start_weights: z.array(startWeightSchema).max(140).readonly().optional(),
    replace: z.boolean().optional(),
  })
  .refine((body) => (body.program_id === undefined) !== (body.repeat_of === undefined), {
    message: "Give exactly one of program_id and repeat_of.",
  })
  .readonly();

export const programRunPatchSchema = z
  .strictObject({
    weekdays: weekdaysSchema.optional(),
    progressive: z.boolean().optional(),
    status: z.literal("ended").optional(),
    dismissed: z.literal(true).optional(),
    exercises: z.array(startWeightSchema).max(140).readonly().optional(),
  })
  .readonly();

export const nextPlanSchema = z.strictObject({ planned_on: z.iso.date().optional() }).readonly();

/**
 * ?available=band,kettlebell on the program and ready-workout lists (ADR-037): only items whose
 * requires fit. Bodyweight is always available; an empty value means bodyweight only.
 */
export const availableQuerySchema = z.object({
  available: z
    .string()
    .max(200)
    .transform((value): string[] => value.split(",").filter((item) => item.length > 0))
    .pipe(z.array(exerciseEquipmentSchema))
    .optional(),
});
