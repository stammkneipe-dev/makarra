import { z } from "zod";
import { exerciseIdSchema, liftSchema, repsSchema } from "./set-schemas";
import { programCreateSchema, programExerciseCreateSchema } from "./program-schemas";

const program = programCreateSchema.unwrap().shape;
const exercise = programExerciseCreateSchema.unwrap().shape;

const target = z
  .strictObject({
    exercise_id: exerciseIdSchema,
    sets: exercise.sets,
    reps: repsSchema,
    rest_seconds: exercise.rest_seconds.unwrap(),
    suggested_weight_kg: liftSchema.nullable(),
  })
  .readonly();

const workout = z
  .strictObject({
    title: program.title,
    exercises: z.array(target).min(1).max(20).readonly(),
  })
  .readonly();

export const trainerTemplate = z
  .strictObject({
    title: program.title,
    description: program.description.unwrap(),
    weeks: program.weeks,
    sessions_per_week: program.sessions_per_week,
    workouts: z.array(workout).min(1).max(7).readonly(),
  })
  .readonly();

export type TrainerTemplate = z.infer<typeof trainerTemplate>;

export type Target = z.infer<typeof target>;

export type CatalogItem = {
  readonly id: string;
  /** German display name, falling back to English. */
  readonly name: string;
  readonly name_de: string | null;
  readonly name_en: string;
};

export const templateColumn = z
  .string()
  .max(60000)
  .transform((text, ctx: Readonly<Pick<z.RefinementCtx<string>, "addIssue">>) => {
    try {
      return trainerTemplate.parse(JSON.parse(text));
    } catch {
      ctx.addIssue({ code: "custom", message: "Invalid template." });

      return z.NEVER;
    }
  });

export const savedTemplate = z
  .object({
    id: z.uuid(),
    definition: templateColumn,
    updated_at: z.string(),
  })
  .readonly();

export type SavedTemplate = z.infer<typeof savedTemplate>;
