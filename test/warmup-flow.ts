import { expect } from "vitest";
import { z } from "zod";

import { GLOBAL_EXERCISE_ID, send, StrengthSchema } from "./training-flow";

/** Wednesday 2026-12-02 in Berlin. */
export const NOW = Date.UTC(2026, 11, 2, 12);

export type Lift = readonly [reps: number, weightKg: number];

function sets(lifts: readonly Lift[]): { reps: number; weight_kg: number }[] {
  return lifts.map(([reps, weightKg]) => ({ reps, weight_kg: weightKg }));
}

/** A squat-only strength session with the given warm-ups and work sets. */
export function squatBody(
  performedOn: string,
  warmups: readonly Lift[],
  work: readonly Lift[],
): string {
  return JSON.stringify({
    type: "strength",
    performed_on: performedOn,
    exercises: [{ exercise_id: GLOBAL_EXERCISE_ID, warmup_sets: sets(warmups), sets: sets(work) }],
  });
}

export async function logSquat(
  token: string,
  performedOn: string,
  warmups: readonly Lift[],
  work: readonly Lift[],
): Promise<z.infer<typeof StrengthSchema>> {
  const response = await send(
    token,
    "POST",
    "/api/sessions",
    squatBody(performedOn, warmups, work),
  );

  expect(response.status).toBe(201);

  return StrengthSchema.parse(await response.json());
}

const IssuesSchema = z.object({
  error: z.object({
    code: z.string(),
    details: z.object({ issues: z.array(z.object({ path: z.string() })) }),
  }),
});

/** Status and first issue path of a refused request. */
export async function refusal(
  token: string,
  method: string,
  path: string,
  json: string,
): Promise<{ status: number; path: string | undefined }> {
  const response = await send(token, method, path, json);
  const body = IssuesSchema.parse(await response.json());

  return { status: response.status, path: body.error.details.issues[0]?.path };
}

export const BestSchema = z.object({
  best_weight: z.object({ weight_kg: z.number() }).nullable(),
});

export const SuggestionSchema = z.object({
  suggestion: z.object({
    kind: z.string(),
    weight_kg: z.number().optional(),
    sets: z.number().optional(),
    targets: z.array(z.object({ set_number: z.number(), reps: z.number() })).optional(),
  }),
});

type Entries = Readonly<{
  exercises: readonly Readonly<{ id: string; warmup_sets: readonly Readonly<{ id: string }>[] }>[];
}>;

export function entryIdOf(session: Entries): string {
  return session.exercises[0]?.id ?? "";
}

export function warmupIdOf(session: Entries): string {
  return session.exercises[0]?.warmup_sets[0]?.id ?? "";
}
