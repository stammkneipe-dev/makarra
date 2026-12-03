import { describe, expect, it } from "vitest";

import type { RoutineExercise, RoutineSet } from "../src/domain/routines";
import { loggedSet } from "../src/domain/set-kind";
import { carryOver } from "../src/domain/template-carry";
import { isWorkSet, splitSets } from "../src/domain/warmups";

const NONE = { duration_s: null, distance_m: null, level: null };

function target(reps: number, warmup: boolean): RoutineSet {
  return { reps, weight_kg: 20, rest_seconds: 60, warmup, ...NONE };
}

function stored(exerciseId: string, warmupReps: readonly number[]): RoutineExercise {
  return {
    exercise_id: exerciseId,
    notes: null,
    superset: null,
    warmup_sets: warmupReps.map((reps) => target(reps, true)),
    sets: [target(8, false)],
  };
}

describe("isWorkSet and splitSets", () => {
  it("splits by role and keeps the order", () => {
    const sets = [
      { id: "a", warmup: true },
      { id: "b", warmup: false },
      { id: "c", warmup: true },
    ];

    expect(isWorkSet({ warmup: false })).toBe(true);
    expect(splitSets(sets)).toEqual({
      warmup_sets: [sets[0], sets[2]],
      sets: [sets[1]],
    });
  });
});

describe("loggedSet with a role", () => {
  it("keeps the role on strength and refuses it on cardio", () => {
    expect(loggedSet("strength", { reps: 10, weight_kg: 0 }, true)).toMatchObject({
      ok: true,
      value: { warmup: true, weight_kg: 0 },
    });
    expect(loggedSet("cardio", { duration_s: 60 }, true)).toMatchObject({
      ok: false,
      issue: { path: "warmup" },
    });
  });
});

describe("carryOver", () => {
  const library = [stored("squat", [10]), stored("bench", []), stored("squat", [5, 3])];

  it("matches the second squat to the second stored squat for an old app", () => {
    const result = carryOver(library, [
      { exercise_id: "bench", sets: [] },
      { exercise_id: "squat", sets: [] },
      { exercise_id: "squat", sets: [] },
      { exercise_id: "row", sets: [] },
    ]);

    const reps: (number | undefined)[][] = [];

    for (const exercise of result) {
      const row: (number | undefined)[] = [];

      for (const set of exercise.warmup_sets) row.push(set.reps);

      reps.push(row);
    }

    expect(reps).toEqual([[], [10], [5, 3], []]);
  });

  it("trusts a new app once any exercise sends the key", () => {
    const result = carryOver(library, [
      { exercise_id: "squat", warmup_sets: [], sets: [] },
      { exercise_id: "squat", sets: [] },
    ]);

    expect([result[0]?.warmup_sets, result[1]?.warmup_sets]).toEqual([[], []]);
  });
});
