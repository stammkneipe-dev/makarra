import { z } from "zod";

import { send } from "./training-flow";

const RuleSchema = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("none") }),
  z.strictObject({
    kind: z.literal("linear"),
    increment_kg: z.number(),
    deload_after: z.number(),
    deload_percent: z.number(),
  }),
  z.strictObject({
    kind: z.literal("double"),
    rep_min: z.number(),
    rep_max: z.number(),
    increment_kg: z.number(),
    deload_after: z.number(),
    deload_percent: z.number(),
  }),
]);

const targets = {
  exercise_id: z.string(),
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
  exercise_display_name: z.string(),
  sets: z.number(),
  reps: z.number(),
  rest_seconds: z.number(),
  duration_s: z.number().nullable(),
  distance_m: z.number().nullable(),
  level: z.number().nullable(),
  main: z.boolean(),
  progression: RuleSchema,
  warmup_sets: z.array(
    z.strictObject({
      reps: z.number(),
      weight_kg: z.number().nullable(),
      rest_seconds: z.number(),
    }),
  ),
};

export const ProgramSchema = z.strictObject({
  id: z.string(),
  builtin: z.boolean(),
  client_request_id: z.string().nullable(),
  title: z.string(),
  description: z.string().nullable(),
  display_title: z.string(),
  display_description: z.string().nullable(),
  experience: z.enum(["beginner", "intermediate"]),
  equipment: z.enum(["gym", "dumbbells", "home"]),
  sessions_per_week: z.number(),
  weeks: z.number(),
  deload_week: z.number().nullable(),
  deload_load_percent: z.number(),
  next_program_id: z.string().nullable(),
  categories: z.array(z.string()),
  requires: z.array(z.string()),
  workouts: z.array(
    z.strictObject({
      id: z.string(),
      position: z.number(),
      title: z.string(),
      display_title: z.string(),
      estimated_minutes: z.number(),
      exercises: z.array(
        z.strictObject({
          id: z.string(),
          position: z.number(),
          suggested_weight_kg: z.number().nullable(),
          exercise_equipment: z.string().nullable(),
          notes: z.string().nullable(),
          superset: z.number().nullable(),
          ...targets,
        }),
      ),
    }),
  ),
  created_at: z.string(),
  updated_at: z.string(),
});

export const ProgramListSchema = z.strictObject({ programs: z.array(ProgramSchema) });

export const RunSchema = z.strictObject({
  id: z.string(),
  client_request_id: z.string().nullable(),
  program_id: z.string().nullable(),
  title: z.string(),
  status: z.enum(["active", "completed", "ended"]),
  weekdays: z.array(z.number()),
  progressive: z.boolean(),
  sessions_per_week: z.number(),
  weeks: z.number(),
  deload_week: z.number().nullable(),
  sessions_done: z.number(),
  sessions_total: z.number(),
  started_on: z.string(),
  finished_on: z.string().nullable(),
  next: z
    .strictObject({
      number: z.number(),
      week: z.number(),
      workout_title: z.string(),
      deload: z.boolean(),
      plan_id: z.string().nullable(),
      planned_on: z.string().nullable(),
    })
    .nullable(),
  workouts: z.array(
    z.strictObject({
      title: z.string(),
      exercise_ids: z.array(z.string()),
      supersets: z.array(z.number().nullable()),
    }),
  ),
  exercises: z.array(
    z.strictObject({
      ...targets,
      start_weight_kg: z.number().nullable(),
      weight_kg: z.number().nullable(),
      last_lifted_kg: z.number().nullable(),
      fail_streak: z.number(),
    }),
  ),
  summary: z
    .strictObject({
      sessions_done: z.number(),
      volume_kg: z.number(),
      lifts: z.array(
        z.strictObject({
          exercise_id: z.string(),
          exercise_name: z.string(),
          exercise_name_de: z.string().nullable(),
          exercise_display_name: z.string(),
          start_weight_kg: z.number().nullable(),
          last_lifted_kg: z.number().nullable(),
          gained_kg: z.number().nullable(),
        }),
      ),
    })
    .nullable(),
  created_at: z.string(),
  updated_at: z.string(),
});

type Rule = z.infer<typeof RuleSchema>;

export interface ExerciseBody {
  readonly exercise_id: string;
  readonly sets?: number;
  readonly reps?: number;
  readonly duration_s?: number;
  readonly main?: boolean;
  readonly progression?: Readonly<Rule>;
  readonly warmup_sets?: readonly { readonly reps: number; readonly weight_kg?: number }[];
  readonly superset?: number | null;
}

export interface WorkoutBody {
  readonly title: string;
  readonly template_id?: string;
  readonly exercises?: readonly ExerciseBody[];
}

/** Optional program fields a test sets on top of the defaults. */
export interface ProgramFields {
  readonly client_request_id?: string;
  readonly title?: string;
  readonly sessions_per_week?: number;
  readonly weeks?: number;
  readonly deload_week?: number;
  readonly workouts?: readonly WorkoutBody[];
}

/** A custom two-workout program on catalog exercises, 3 per week for 1 week. */
export function customProgramBody(fields: Readonly<ProgramFields> = {}): string {
  return JSON.stringify({
    title: "Mein Plan",
    sessions_per_week: 3,
    weeks: 1,
    workouts: [
      {
        title: "Tag A",
        exercises: [
          { exercise_id: "barbell-squat", sets: 3, reps: 5, main: true },
          { exercise_id: "rowing-machine", sets: 1, duration_s: 300 },
        ],
      },
      {
        title: "Tag B",
        exercises: [
          {
            exercise_id: "seated-cable-rows",
            sets: 3,
            progression: {
              kind: "double",
              rep_min: 8,
              rep_max: 12,
              increment_kg: 2.5,
              deload_after: 3,
              deload_percent: 10,
            },
          },
        ],
      },
    ],
    ...fields,
  });
}

export async function createProgram(
  token: string,
  json: string = customProgramBody(),
): Promise<z.infer<typeof ProgramSchema>> {
  const response = await send(token, "POST", "/api/programs", json);

  return ProgramSchema.parse(await response.json());
}
