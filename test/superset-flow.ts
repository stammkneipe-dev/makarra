import { expect } from "vitest";
import { z } from "zod";

import { NOW, sendAt } from "./template-flow";
import { send, StrengthSchema } from "./training-flow";

export const BENCH = "barbell-bench-press-medium-grip";
export const ROW = "bent-over-barbell-row";
export const SQUAT = "barbell-squat";
export const ROWER = "rowing-machine";

const WORK = [
  { reps: 8, weight_kg: 60 },
  { reps: 8, weight_kg: 60 },
];

/** A target exercise body: two work sets, an optional superset number. */
export function target(exerciseId: string, superset?: number | null): object {
  return superset === undefined
    ? { exercise_id: exerciseId, sets: WORK }
    : { exercise_id: exerciseId, superset, sets: WORK };
}

/** Bench and row as superset 1, then squat alone. */
export const PAIR = [target(BENCH, 1), target(ROW, 1), target(SQUAT, null)];

export function planJson(exercises: readonly object[]): string {
  return JSON.stringify({ planned_on: "2026-12-10", title: "Oberkörper", exercises });
}

export function templateJson(
  exercises: readonly object[],
  weekdays: readonly number[] = [],
): string {
  return JSON.stringify({ title: "Oberkörper", weekdays, exercises });
}

export function sessionJson(exercises: readonly object[]): string {
  return JSON.stringify({ type: "strength", performed_on: "2026-12-01", exercises });
}

export function numbersOf(
  exercises: readonly Readonly<{ superset: number | null }>[] | undefined,
): (number | null)[] {
  return (exercises ?? []).map((exercise) => exercise.superset);
}

/** The id of the entry at index, or "" (a request to it then 404s and the test fails). */
export function entryAt(
  session: Readonly<{ exercises: readonly Readonly<{ id: string }>[] }>,
  index: number,
): string {
  return session.exercises[index]?.id ?? "";
}

/** The id of the first work set of the first entry. */
export function firstSetId(
  session: Readonly<{
    exercises: readonly Readonly<{ sets: readonly Readonly<{ id: string }>[] }>[];
  }>,
): string {
  return session.exercises[0]?.sets[0]?.id ?? "";
}

/** Five adjacent strength entries with superset 3. */
export const FIVE = [BENCH, ROW, BENCH, ROW, BENCH].map((id) => target(id, 3));

export async function logPair(token: string): Promise<ReturnType<typeof StrengthSchema.parse>> {
  const response = await send(token, "POST", "/api/sessions", sessionJson(PAIR));

  expect(response.status).toBe(201);

  return StrengthSchema.parse(await response.json());
}

const IssueSchema = z.object({
  error: z.object({ details: z.object({ issues: z.array(z.object({ path: z.string() })) }) }),
});

/** Status and first issue path of a refused request. */
export async function refusalPath(
  token: string,
  method: string,
  path: string,
  json: string,
): Promise<{ status: number; path: string | undefined }> {
  const response = await sendAt(NOW, token, method, path, json);
  const body = IssueSchema.parse(await response.json());

  return { status: response.status, path: body.error.details.issues[0]?.path };
}
