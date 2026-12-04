import { expect } from "vitest";
import { z } from "zod";

import { send, StrengthSchema } from "./training-flow";

export const PLANK = "plank";

type SetBody = Readonly<Record<string, number>>;

/** A strength session body with one entry of the given sets, plank by default. */
export function sessionBody(sets: readonly SetBody[], exerciseId: string = PLANK): string {
  return JSON.stringify({
    type: "strength",
    performed_on: "2026-12-01",
    exercises: [{ exercise_id: exerciseId, sets }],
  });
}

/** A strength session with one plank entry of the given sets. */
export async function plankSession(
  token: string,
  performedOn: string,
  sets: readonly SetBody[],
): Promise<z.infer<typeof StrengthSchema>> {
  const body = JSON.stringify({
    type: "strength",
    performed_on: performedOn,
    exercises: [{ exercise_id: PLANK, sets }],
  });

  const response = await send(token, "POST", "/api/sessions", body);

  expect(response.status).toBe(201);

  return StrengthSchema.parse(await response.json());
}

/** Entry and first set id of the session's only entry. */
export function plankIds(
  session: Readonly<{
    exercises: readonly Readonly<{ id: string; sets: readonly Readonly<{ id: string }>[] }>[];
  }>,
): [string, string] {
  const entry = session.exercises[0];

  return [entry?.id ?? "", entry?.sets[0]?.id ?? ""];
}

/** Measure of an exercise in a search_exercises result. */
export function measureOf(
  exercises: readonly Readonly<{ id: string; measure: string }>[],
  id: string,
): string | undefined {
  return exercises.find((exercise) => exercise.id === id)?.measure;
}

const IssuesSchema = z.object({
  error: z.object({ details: z.object({ issues: z.array(z.object({ path: z.string() })) }) }),
});

/** Sends the body and reads the status and the first validation path. */
export async function refusal(
  token: string,
  method: string,
  path: string,
  body: string,
): Promise<{ status: number; path: string | undefined }> {
  const response = await send(token, method, path, body);
  const parsed = IssuesSchema.safeParse(await response.json());

  return {
    status: response.status,
    path: parsed.success ? parsed.data.error.details.issues[0]?.path : undefined,
  };
}

/** A custom one-workout program with three plank sets of 30 s under the given rule. */
export function plankProgram(progression: Readonly<Record<string, string | number>>): string {
  return JSON.stringify({
    title: "Core",
    sessions_per_week: 2,
    weeks: 4,
    workouts: [
      { title: "A", exercises: [{ exercise_id: PLANK, sets: 3, duration_s: 30, progression }] },
    ],
  });
}

const HoldSchema = z.object({ duration_s: z.number().nullable(), weight_kg: z.number() });

export const TimeBestSchema = z.object({
  best_duration: HoldSchema.nullable(),
  best_epley: z.object({ epley_1rm: z.number() }).nullable(),
});

export const TimeSuggestionSchema = z.object({
  suggestion: z.object({
    kind: z.string(),
    sets: z
      .array(
        z.object({
          set_number: z.number(),
          reps: z.number(),
          weight_kg: z.number(),
          duration_s: z.number(),
        }),
      )
      .optional(),
  }),
});

export const VolumeWeekSchema = z.object({
  weeks: z.array(
    z.object({
      muscles: z.array(
        z.object({
          muscle: z.string(),
          sets: z.number(),
          direct_sets: z.number(),
          tonnage_kg: z.number(),
        }),
      ),
    }),
  ),
});

export const OverviewHoldSchema = z.object({
  exercises: z.array(
    z.object({
      last_best: z.object({ duration_s: z.number().nullable() }),
      last_e1rm_kg: z.number().nullable(),
    }),
  ),
});

export const IdRowsSchema = z.array(z.object({ id: z.string() }));

export const SearchMeasureSchema = z.object({
  exercises: z.array(z.object({ id: z.string(), measure: z.string() })),
});
