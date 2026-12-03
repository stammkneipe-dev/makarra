import { describe, expect, it } from "vitest";

import type { RunExerciseState } from "../src/domain/program-progression";
import type { ScheduledRun } from "../src/domain/programs";
import {
  isDeload,
  normalizeProgram,
  plannedExercises,
  programSchedule,
  sessionsTotal,
  weekOf,
  workoutIndex,
} from "../src/domain/programs";

const NONE = { duration_s: null, distance_m: null, level: null };

const RUN: ScheduledRun = {
  sessions_per_week: 3,
  weeks: 8,
  deload_week: 5,
  deload_load_percent: 70,
  workouts: [
    { title: "A", exercise_ids: ["barbell-squat", "rowing-machine"] },
    { title: "B", exercise_ids: ["barbell-squat"] },
  ],
  sessions_done: 0,
  status: "active",
  weekdays: [1, 3, 5],
};

const SQUAT: RunExerciseState = {
  exercise_id: "barbell-squat",
  sets: 3,
  reps: 5,
  rest_seconds: 180,
  ...NONE,
  main: true,
  progression: { kind: "linear", increment_kg: 5, deload_after: 3, deload_percent: 10 },
  warmup_sets: [{ reps: 8, weight_kg: 20, rest_seconds: 60 }],
  start_weight_kg: 60,
  weight_kg: 62.5,
  last_lifted_kg: null,
  fail_streak: 0,
};

const ROWER: RunExerciseState = {
  ...SQUAT,
  exercise_id: "rowing-machine",
  sets: 1,
  reps: 1,
  duration_s: 300,
  level: 4,
  main: false,
  progression: { kind: "none" },
  warmup_sets: [],
  start_weight_kg: null,
  weight_kg: 50,
};

describe("program sequence", () => {
  it("alternates workouts and counts weeks by sessions", () => {
    expect([1, 2, 3, 4].map((n) => workoutIndex(RUN, n))).toEqual([0, 1, 0, 1]);

    const three = { ...RUN, workouts: [...RUN.workouts, { title: "C", exercise_ids: [] }] };

    expect([1, 2, 3, 4].map((n) => workoutIndex(three, n))).toEqual([0, 1, 2, 0]);
    expect(weekOf(RUN, 4)).toBe(2);
    expect(sessionsTotal(RUN)).toBe(24);
    expect([12, 13, 15, 16].map((n) => isDeload(RUN, n))).toEqual([false, true, true, false]);
  });
});

describe("programSchedule", () => {
  // Saturday 2026-12-05.
  const SATURDAY = "2026-12-05";

  it("plans Mon, Wed, Fri with the next numbers", () => {
    expect(programSchedule(SATURDAY, RUN, [], []).create).toEqual([
      { planned_on: "2026-12-07", number: 1 },
      { planned_on: "2026-12-09", number: 2 },
      { planned_on: "2026-12-11", number: 3 },
    ]);
  });

  it("skips handled days and stops at the total", () => {
    expect(programSchedule(SATURDAY, RUN, ["2026-12-09"], []).create).toHaveLength(2);

    const late = programSchedule(SATURDAY, { ...RUN, sessions_done: 23 }, [], []);

    expect(late.create).toEqual([{ planned_on: "2026-12-07", number: 24 }]);
  });

  it("renumbers an open plan after a counted session, and drops plans past the end", () => {
    const open = [{ id: "thu", planned_on: "2026-12-10", program_session: 2 }];

    const tuesday = programSchedule(
      "2026-12-08",
      { ...RUN, sessions_done: 2 },
      ["2026-12-09", "2026-12-11"],
      open,
    );

    expect(tuesday.renumber).toEqual([{ plan_id: "thu", number: 3 }]);

    const done = programSchedule("2026-12-08", { ...RUN, sessions_done: 24 }, [], open);

    expect(done).toEqual({ create: [], renumber: [], drop: ["thu"] });
  });
});

describe("plannedExercises", () => {
  it("lowers weights in the deload week to the load step; cardio never gets a weight", () => {
    // Session 13 is the first of week 5.
    const [squat, rower] = plannedExercises(RUN, [SQUAT, ROWER], 13);

    expect(squat?.sets).toHaveLength(3);
    expect(squat?.warmup_sets).toEqual([
      { reps: 8, weight_kg: 20, rest_seconds: 60, ...NONE, warmup: true },
    ]);
    expect(squat?.sets[0]).toMatchObject({ reps: 5, weight_kg: 42.5, rest_seconds: 180 });
    expect(rower?.sets[0]).toMatchObject({ reps: 1, weight_kg: null, duration_s: 300, level: 4 });
    expect(plannedExercises(RUN, [SQUAT, ROWER], 1)[0]?.sets[0]?.weight_kg).toBe(62.5);
  });
});

describe("normalizeProgram", () => {
  it("aligns a repeated exercise to its first entry", () => {
    const base = { ...SQUAT, notes: null };

    const [, second] = normalizeProgram([
      { title: "A", exercises: [base] },
      { title: "B", exercises: [{ ...base, sets: 5, reps: 3, notes: "eng" }] },
    ]);

    expect(second?.exercises[0]).toMatchObject({ sets: 3, reps: 5, notes: "eng" });
  });
});
