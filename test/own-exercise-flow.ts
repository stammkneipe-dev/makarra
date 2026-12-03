import { expect } from "vitest";
import { z } from "zod";
import { ExerciseSchema, send } from "./training-flow";

const ConflictBodySchema = z.object({
  error: z.object({
    code: z.literal("conflict"),
    details: z.object({ id: z.string(), reason: z.string() }),
  }),
});

const ValidationBodySchema = z.object({
  error: z.object({
    code: z.literal("validation"),
    details: z.object({ issues: z.array(z.object({ path: z.string() })) }),
  }),
});

const ListSchema = z.object({ exercises: z.array(ExerciseSchema) });

export type OwnExercise = z.infer<typeof ExerciseSchema>;

export type Json =
  | string
  | number
  | boolean
  | null
  | readonly Json[]
  | { readonly [key: string]: Json };

/** A JSON request: method, path, and an optional body, sent with the user's token. */
export type Call = readonly [method: string, path: string, body?: Json];

function sendCall(token: string, call: Call): Promise<Response> {
  const [method, path, body] = call;

  return send(token, method, path, body === undefined ? undefined : JSON.stringify(body));
}

export async function createOwn(token: string, body: Json): Promise<OwnExercise> {
  const response = await sendCall(token, ["POST", "/api/exercises", body]);

  expect(response.status).toBe(201);

  return ExerciseSchema.parse(await response.json());
}

export async function patchOwn(token: string, id: string, body: Json): Promise<OwnExercise> {
  const response = await sendCall(token, ["PATCH", "/api/exercises/" + id, body]);

  expect(response.status).toBe(200);

  return ExerciseSchema.parse(await response.json());
}

export async function statusOf(token: string, call: Call): Promise<number> {
  return (await sendCall(token, call)).status;
}

/** The 409 reason and id of the call. */
export async function conflictOf(
  token: string,
  call: Call,
): Promise<{ status: number; reason: string; id: string }> {
  const response = await sendCall(token, call);
  const body = ConflictBodySchema.parse(await response.json());

  return { status: response.status, reason: body.error.details.reason, id: body.error.details.id };
}

/** The paths of the 400 issues of the call. */
export async function issuePaths(token: string, call: Call): Promise<string[]> {
  const response = await sendCall(token, call);

  expect(response.status).toBe(400);

  return ValidationBodySchema.parse(await response.json()).error.details.issues.map(
    (issue) => issue.path,
  );
}

export async function listedIds(token: string, query = ""): Promise<string[]> {
  const response = await send(token, "GET", "/api/exercises" + query);

  expect(response.status).toBe(200);

  const ids: string[] = [];

  for (const exercise of ListSchema.parse(await response.json()).exercises) ids.push(exercise.id);

  return ids;
}

/** The user's own exercise in GET /api/export. */
export async function exportedOwn(token: string, id: string): Promise<OwnExercise | undefined> {
  const response = await send(token, "GET", "/api/export");
  const exported = z.object({ exercises: z.array(ExerciseSchema) }).parse(await response.json());

  for (const exercise of exported.exercises) if (exercise.id === id) return exercise;

  return undefined;
}

export async function strengthSession(token: string, exerciseId: string): Promise<void> {
  const entry = { exercise_id: exerciseId, sets: [{ reps: 8, weight_kg: 40 }] };
  const session = { type: "strength", performed_on: "2026-12-01", exercises: [entry] };

  expect(await statusOf(token, ["POST", "/api/sessions", session])).toBe(201);
}
