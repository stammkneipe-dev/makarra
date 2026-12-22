import { env } from "cloudflare:workers";
import { expect } from "vitest";
import { z } from "zod";
import { appFetch, createBrowserToken, loginSessionCookie } from "./auth-flow";

const MUSCLE_IDS = [
  "chest",
  "back",
  "shoulders",
  "biceps",
  "triceps",
  "forearms",
  "quads",
  "hamstrings",
  "glutes",
  "calves",
  "abs",
] as const;

export const GLOBAL_EXERCISE_ID = "barbell-squat";

export const ExerciseSchema = z.strictObject({
  id: z.string(),
  user_id: z.string().nullable(),
  name: z.string(),
  muscle_group: z.string(),
  kind: z.enum(["strength", "bike", "cardio"]),
  video_url: z.string().nullable(),
  name_de: z.string().nullable(),
  instructions: z.array(z.string()),
  instructions_de: z.array(z.string()),
  image_count: z.number().int().min(0),
  created_at: z.string(),
  muscles: z.array(
    z.strictObject({
      muscle: z.enum(MUSCLE_IDS),
      role: z.enum(["primary", "secondary"]),
    }),
  ),
  equipment: z
    .enum(["barbell", "dumbbell", "kettlebell", "cable", "machine", "bodyweight", "band", "other"])
    .nullable(),
  equipment_free: z.boolean().optional(),
  notes: z.string().nullable(),
  archived_at: z.string().nullable(),
  measure: z.enum(["reps", "time"]),
  display_name: z.string(),
  display_instructions: z.array(z.string()),
});

export const SetSchema = z.strictObject({
  id: z.string(),
  set_number: z.number(),
  reps: z.number(),
  weight_kg: z.number(),
  duration_s: z.number().nullable(),
  distance_m: z.number().nullable(),
  level: z.number().nullable(),
  warmup: z.boolean(),
  set_type: z.enum(["normal", "drop", "failure", "rest_pause"]),
  rpe: z.number().nullable(),
  rir: z.number().nullable(),
});

export const EntrySchema = z.strictObject({
  id: z.string(),
  exercise_id: z.string(),
  exercise_name: z.string(),
  exercise_name_de: z.string().nullable(),
  exercise_display_name: z.string(),
  exercise_measure: z.enum(["reps", "time"]),
  exercise_equipment: z
    .enum(["barbell", "dumbbell", "kettlebell", "cable", "machine", "bodyweight", "band", "other"])
    .nullable(),
  position: z.number(),
  notes: z.string().nullable(),
  superset: z.number().nullable(),
  warmup_sets: z.array(SetSchema),
  sets: z.array(SetSchema),
});

const sessionCommon = {
  id: z.string(),
  client_request_id: z.string().nullable(),
  performed_on: z.string(),
  notes: z.string().nullable(),
  created_at: z.string(),
  updated_at: z.string(),
};

export const StrengthSchema = z.strictObject({
  ...sessionCommon,
  type: z.literal("strength"),
  exercises: z.array(EntrySchema),
});

// Strict: a bike session must not carry an exercises field.
export const BikeSchema = z.strictObject({
  ...sessionCommon,
  type: z.literal("bike"),
  duration_min: z.number(),
  distance_km: z.number().nullable(),
  kcal: z.number().nullable(),
});

export const SwimSchema = z.strictObject({
  ...sessionCommon,
  type: z.literal("swim"),
  duration_min: z.number(),
  distance_m: z.number().nullable(),
  pool_length_m: z.number().nullable(),
  kcal: z.number().nullable(),
});

export const SessionSchema = z.discriminatedUnion("type", [StrengthSchema, BikeSchema, SwimSchema]);

const ExerciseListSchema = z.object({ exercises: z.array(ExerciseSchema) });

const SessionListSchema = z.object({ sessions: z.array(SessionSchema) });

export const CUSTOM_EXERCISE = JSON.stringify({
  name: "Eigenes Kabelrudern",
  muscle_group: "back",
  kind: "strength",
  video_url: "https://example.com/row",
});

export const DeletedSchema = z.strictObject({ deleted: z.literal(true), id: z.string() });

export const ErrorCodeSchema = z.object({ error: z.object({ code: z.string() }) });

export async function seedGlobalExercise(): Promise<void> {
  await env.DB.prepare(
    "INSERT OR IGNORE INTO exercises (id, user_id, name, muscle_group, kind, video_url, created_at)" +
      " VALUES (?1, NULL, 'Barbell Squat', 'legs', 'strength', NULL, '2026-01-01T00:00:00.000Z')",
  )
    .bind(GLOBAL_EXERCISE_ID)
    .run();
}

/** Logs a fresh user in through the OIDC flow and mints an API token for them. */
export async function userToken(subject: string): Promise<string> {
  await seedGlobalExercise();

  const session = await loginSessionCookie({ subject, email: subject + "@example.com" });

  return createBrowserToken(session, "Coach " + subject);
}

export function send(
  token: string,
  method: string,
  path: string,
  json?: string,
): Promise<Response> {
  const headers = new Headers({ Authorization: "Bearer " + token });

  if (json !== undefined) headers.set("content-type", "application/json");

  return appFetch(path, json === undefined ? { method, headers } : { method, headers, body: json });
}

/** Sends the request and reads the status and error code a caller branches on. */
export async function failure(
  token: string,
  method: string,
  path: string,
  json?: string,
): Promise<{ status: number; code: string }> {
  const response = await send(token, method, path, json);

  return { status: response.status, code: ErrorCodeSchema.parse(await response.json()).error.code };
}

/** A strength session with one entry of two sets on the global exercise. */
export async function createStrength(
  token: string,
  performedOn: string,
): Promise<z.infer<typeof StrengthSchema>> {
  const response = await send(
    token,
    "POST",
    "/api/sessions",
    JSON.stringify({
      type: "strength",
      performed_on: performedOn,
      exercises: [
        {
          exercise_id: GLOBAL_EXERCISE_ID,
          sets: [
            { reps: 8, weight_kg: 60 },
            { reps: 6, weight_kg: 70 },
          ],
        },
      ],
    }),
  );

  return StrengthSchema.parse(await response.json());
}

export async function createExercise(token: string): Promise<z.infer<typeof ExerciseSchema>> {
  const response = await send(token, "POST", "/api/exercises", CUSTOM_EXERCISE);
  expect(response.status).toBe(201);

  return ExerciseSchema.parse(await response.json());
}

export async function createBike(
  token: string,
  performedOn: string,
): Promise<z.infer<typeof BikeSchema>> {
  const body = { type: "bike", performed_on: performedOn, duration_min: 45, kcal: 400 };
  const response = await send(token, "POST", "/api/sessions", JSON.stringify(body));
  expect(response.status).toBe(201);

  return BikeSchema.parse(await response.json());
}

export async function exerciseIds(token: string): Promise<string[]> {
  const response = await send(token, "GET", "/api/exercises");
  expect(response.status).toBe(200);

  const ids: string[] = [];

  for (const exercise of ExerciseListSchema.parse(await response.json()).exercises)
    ids.push(exercise.id);

  return ids;
}

export async function sessionDates(token: string, query: string): Promise<string[]> {
  const response = await send(token, "GET", "/api/sessions" + query);
  expect(response.status).toBe(200);

  const dates: string[] = [];

  for (const session of SessionListSchema.parse(await response.json()).sessions)
    dates.push(session.performed_on);

  return dates;
}

/** Every in-scope item route, aimed at one user's ids. */
export function itemRequests(
  exerciseId: string,
  sessionId: string,
  entryId: string,
  setId: string,
): readonly (readonly [string, string, string?])[] {
  const setBody = JSON.stringify({ reps: 1, weight_kg: 1 });
  const notes = JSON.stringify({ notes: "Stolen" });

  return [
    ["GET", "/api/exercises/" + exerciseId],
    ["PATCH", "/api/exercises/" + exerciseId, JSON.stringify({ name: "Stolen" })],
    ["DELETE", "/api/exercises/" + exerciseId],
    ["GET", "/api/sessions/" + sessionId],
    ["PATCH", "/api/sessions/" + sessionId, notes],
    ["DELETE", "/api/sessions/" + sessionId],
    [
      "POST",
      "/api/sessions/" + sessionId + "/exercises",
      JSON.stringify({ exercise_id: GLOBAL_EXERCISE_ID }),
    ],
    ["PATCH", "/api/session-exercises/" + entryId, notes],
    ["DELETE", "/api/session-exercises/" + entryId],
    ["POST", "/api/session-exercises/" + entryId + "/sets", setBody],
    ["PATCH", "/api/sets/" + setId, setBody],
    ["DELETE", "/api/sets/" + setId],
  ];
}
