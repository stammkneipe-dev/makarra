import { describe, expect, it } from "vitest";

import type { RoutineExercise } from "../src/domain/routines";
import type { RunExerciseState } from "../src/domain/program-progression";
import { normalizeProgram, plannedExercises } from "../src/domain/programs";
import { supersetIssue, supersetRuns } from "../src/domain/supersets";
import { carryOver } from "../src/domain/template-carry";
import { numbersOf } from "./superset-flow";

function g(numbers: readonly (number | null)[]): { superset: number | null; kind: "strength" }[] {
  return numbers.map((superset) => ({ superset, kind: "strength" }));
}

function stored(exerciseId: string, superset: number | null): RoutineExercise {
  return { exercise_id: exerciseId, notes: null, superset, warmup_sets: [], sets: [] };
}

describe("supersetRuns", () => {
  it("finds adjacent runs and skips a run of one", () => {
    expect(supersetRuns(g([1, 1, null, 2, 2, 2, 3]))).toEqual([
      [0, 1],
      [3, 4, 5],
    ]);
  });

  it("splits equal numbers that are not adjacent", () => {
    expect(supersetRuns(g([1, 1, null, 1, 1]))).toEqual([
      [0, 1],
      [3, 4],
    ]);
    expect(supersetRuns(g([1, null, 1]))).toEqual([]);
  });
});

describe("supersetIssue", () => {
  it("refuses cardio with a number", () => {
    const entries = [...g([1]), { superset: 1, kind: "cardio" as const }];

    expect(supersetIssue(entries)?.path).toBe("exercises.1.superset");
  });

  it("refuses a fifth adjacent member and accepts four", () => {
    expect(supersetIssue(g([1, 1, 1, 1]))).toBeUndefined();
    expect(supersetIssue(g([null, 1, 1, 1, 1, 1]))?.path).toBe("exercises.5.superset");
  });

  it("accepts cardio without a number next to a group", () => {
    const entries = [...g([1, 1]), { superset: null, kind: "cardio" as const }];

    expect(supersetIssue(entries)).toBeUndefined();
  });
});

describe("carryOver supersets", () => {
  const library = [stored("bench", 1), stored("row", 1), stored("bench", null)];

  it("takes stored numbers per occurrence for an old app", () => {
    const result = carryOver(library, [
      { exercise_id: "row" },
      { exercise_id: "bench" },
      { exercise_id: "bench" },
      { exercise_id: "squat" },
    ]);

    expect(numbersOf(result)).toEqual([1, 1, null, null]);
  });

  it("trusts a new app that sends superset only", () => {
    const result = carryOver(library, [
      { exercise_id: "bench", superset: 2 },
      { exercise_id: "row" },
    ]);

    expect(numbersOf(result)).toEqual([2, null]);
    expect(result[0]?.warmup_sets).toEqual([]);
  });
});

const STATE: RunExerciseState = {
  exercise_id: "bench",
  sets: 2,
  reps: 8,
  rest_seconds: 120,
  duration_s: null,
  distance_m: null,
  level: null,
  main: false,
  progression: { kind: "none" },
  warmup_sets: [],
  start_weight_kg: 40,
  weight_kg: 40,
  last_lifted_kg: null,
  fail_streak: 0,
};

const COPY = { sessions_per_week: 1, weeks: 1, deload_week: null, deload_load_percent: 70 };

describe("program supersets", () => {
  it("plans the workout's numbers by entry", () => {
    const run = {
      ...COPY,
      workouts: [{ title: "A", exercise_ids: ["bench", "row"], supersets: [1, 1] }],
    };

    const planned = plannedExercises(run, [STATE, { ...STATE, exercise_id: "row" }], 1);

    expect(numbersOf(planned)).toEqual([1, 1]);
  });

  it("plans no groups for a run copy from before supersets", () => {
    const run = { ...COPY, workouts: [{ title: "A", exercise_ids: ["bench"] }] };

    expect(plannedExercises(run, [STATE], 1)[0]?.superset).toBeNull();
  });

  it("keeps each entry's own number when normalizing repeated exercises", () => {
    const entry = { ...STATE, notes: null };

    const normalized = normalizeProgram([
      { title: "A", exercises: [{ ...entry, superset: 1 }] },
      { title: "B", exercises: [{ ...entry, reps: 3, superset: null }] },
    ]);

    expect(normalized[1]?.exercises[0]).toMatchObject({ reps: 8, superset: null });
  });
});
