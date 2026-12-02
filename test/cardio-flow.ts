import { expect } from "vitest";
import { z } from "zod";

import { EntrySchema, GLOBAL_EXERCISE_ID, send, StrengthSchema } from "./training-flow";

export const ROWING = "rowing-machine";

type SetBody = Readonly<Record<string, number>>;

const IssuesSchema = z.object({
  error: z.object({ details: z.object({ issues: z.array(z.object({ path: z.string() })) }) }),
});

/** A strength session with a rowing warm-up first and one squat set second. */
export function warmUpSession(performedOn: string, sets: readonly SetBody[]): string {
  return JSON.stringify({
    type: "strength",
    performed_on: performedOn,
    exercises: [
      { exercise_id: ROWING, sets },
      { exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 8, weight_kg: 60 }] },
    ],
  });
}

/** A session with one squat entry whose only set is the given body. */
export function squatSession(set: SetBody): string {
  return JSON.stringify({
    type: "strength",
    performed_on: "2026-12-01",
    exercises: [{ exercise_id: GLOBAL_EXERCISE_ID, sets: [set] }],
  });
}

/** A plan with a rowing warm-up first and one squat target second. */
export function warmUpPlan(sets: readonly SetBody[]): string {
  return JSON.stringify({
    planned_on: "2026-12-03",
    title: "Oberkörper",
    exercises: [
      { exercise_id: ROWING, sets },
      { exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 8 }] },
    ],
  });
}

/** POSTs the body and reads the path of the first validation issue. */
export async function firstIssue(token: string, path: string, body: string): Promise<string> {
  const response = await send(token, "POST", path, body);
  expect(response.status).toBe(400);

  return IssuesSchema.parse(await response.json()).error.details.issues[0]?.path ?? "";
}

export async function createWarmUp(
  token: string,
  sets: readonly SetBody[],
): Promise<z.infer<typeof StrengthSchema>> {
  const response = await send(token, "POST", "/api/sessions", warmUpSession("2026-12-01", sets));
  expect(response.status).toBe(201);

  return StrengthSchema.parse(await response.json());
}

export async function addTreadmill(
  token: string,
  sessionId: string,
): Promise<z.infer<typeof EntrySchema>> {
  const body = JSON.stringify({ exercise_id: "treadmill", sets: [{ duration_s: 600 }] });
  const response = await send(token, "POST", "/api/sessions/" + sessionId + "/exercises", body);
  expect(response.status).toBe(201);

  return EntrySchema.parse(await response.json());
}

/** Entry and set id of the squat that warmUpSession puts second. */
export function squatIds(
  exercises: readonly Readonly<{ id: string; sets: readonly Readonly<{ id: string }>[] }>[],
): [string, string] {
  const squat = exercises[1];

  return [squat?.id ?? "", squat?.sets[0]?.id ?? ""];
}
