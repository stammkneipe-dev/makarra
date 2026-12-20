import { z } from "zod";

import { GLOBAL_EXERCISE_ID, send } from "./training-flow";

export const PlanSetSchema = z.strictObject({
  id: z.string(),
  set_number: z.number(),
  reps: z.number(),
  weight_kg: z.number().nullable(),
  rest_seconds: z.number(),
  duration_s: z.number().nullable(),
  distance_m: z.number().nullable(),
  level: z.number().nullable(),
  warmup: z.boolean(),
});

export const PlanOriginSchema = z.discriminatedUnion("kind", [
  z.strictObject({
    kind: z.literal("manual"),
    origin_on: z.string(),
    origin_weekday: z.number(),
    moved: z.boolean(),
  }),
  z.strictObject({
    kind: z.literal("routine"),
    template_id: z.string(),
    origin_on: z.string(),
    origin_weekday: z.number(),
    moved: z.boolean(),
  }),
  z.strictObject({
    kind: z.literal("program"),
    program_run_id: z.string(),
    origin_on: z.string(),
    origin_weekday: z.number(),
    moved: z.boolean(),
  }),
]);

export const PlanSchema = z.strictObject({
  id: z.string(),
  client_request_id: z.string().nullable(),
  planned_on: z.string(),
  title: z.string(),
  notes: z.string().nullable(),
  status: z.enum(["planned", "done", "skipped"]),
  session_id: z.string().nullable(),
  exercises: z.array(
    z.strictObject({
      id: z.string(),
      exercise_id: z.string(),
      exercise_name: z.string(),
      exercise_name_de: z.string().nullable(),
      exercise_display_name: z.string(),
      exercise_measure: z.enum(["reps", "time"]),
      exercise_equipment: z
        .enum([
          "barbell",
          "dumbbell",
          "kettlebell",
          "cable",
          "machine",
          "bodyweight",
          "band",
          "other",
        ])
        .nullable(),
      position: z.number(),
      notes: z.string().nullable(),
      superset: z.number().nullable(),
      warmup_sets: z.array(PlanSetSchema),
      sets: z.array(PlanSetSchema),
    }),
  ),
  created_at: z.string(),
  updated_at: z.string(),
  program_run_id: z.string().nullable(),
  program_session: z.number().nullable(),
  origin: PlanOriginSchema,
  started_at: z.string().nullable(),
  cancelled_at: z.string().nullable(),
  edited_at: z.string().nullable(),
});

export const PlanListSchema = z.strictObject({ plans: z.array(PlanSchema) });

/** Three sets on the global exercise: the last one without a weight and with a longer rest. */
const PLAN_EXERCISES = [
  {
    exercise_id: GLOBAL_EXERCISE_ID,
    sets: [
      { reps: 8, weight_kg: 60 },
      { reps: 8, weight_kg: 60 },
      { reps: 10, rest_seconds: 180 },
    ],
  },
];

export function planBody(plannedOn: string): string {
  return JSON.stringify({
    planned_on: plannedOn,
    title: "Oberkörper A",
    exercises: PLAN_EXERCISES,
  });
}

export function replayablePlanBody(plannedOn: string, requestId: string): string {
  return JSON.stringify({
    client_request_id: requestId,
    planned_on: plannedOn,
    title: "Oberkörper A",
    exercises: PLAN_EXERCISES,
  });
}

export async function createPlan(
  token: string,
  plannedOn: string,
): Promise<z.infer<typeof PlanSchema>> {
  const response = await send(token, "POST", "/api/plans", planBody(plannedOn));

  return PlanSchema.parse(await response.json());
}
