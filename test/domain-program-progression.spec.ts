import { describe, expect, it } from "vitest";

import type { NamedState, RunExerciseState } from "../src/domain/program-progression";
import {
  defaultRule,
  heaviest,
  outcome,
  programSummary,
  progressed,
  startState,
  volumeKg,
} from "../src/domain/program-progression";
import { advanceRun } from "../src/domain/programs";
import type { LoggedSet } from "../src/domain/set-kind";

const NONE = { duration_s: null, distance_m: null, level: null };

const ON = { progressive: true, deload: false, heaviestKg: null };

function sets(...pairs: readonly (readonly [number, number])[]): LoggedSet[] {
  const list: LoggedSet[] = [];

  for (const [reps, weight] of pairs)
    list.push({ reps, weight_kg: weight, ...NONE, warmup: false });

  return list;
}

function named(state: Readonly<RunExerciseState>): NamedState {
  return {
    ...state,
    exercise_name: state.exercise_id,
    exercise_name_de: null,
    exercise_display_name: state.exercise_id,
  };
}

const LINEAR: RunExerciseState = {
  exercise_id: "barbell-squat",
  sets: 3,
  reps: 5,
  rest_seconds: 180,
  ...NONE,
  main: true,
  progression: { kind: "linear", increment_kg: 5, deload_after: 3, deload_percent: 10 },
  warmup_sets: [],
  start_weight_kg: 60,
  weight_kg: 60,
  last_lifted_kg: null,
  fail_streak: 0,
};

const DOUBLE: RunExerciseState = {
  ...LINEAR,
  exercise_id: "seated-cable-rows",
  reps: 9,
  progression: {
    kind: "double",
    rep_min: 8,
    rep_max: 12,
    increment_kg: 2.5,
    deload_after: 3,
    deload_percent: 10,
  },
};

function run(state: Readonly<RunExerciseState>, logged: readonly LoggedSet[]): RunExerciseState {
  return progressed(state, outcome(state, logged), { ...ON, heaviestKg: 60 }, logged);
}

describe("linear", () => {
  it("adds the increment when every set is met", () => {
    const met = sets([5, 60], [5, 60], [5, 60]);

    expect(run(LINEAR, met).weight_kg).toBe(65);

    const upper = { ...LINEAR, progression: { ...LINEAR.progression, increment_kg: 2.5 } };

    expect(run(upper, met).weight_kg).toBe(62.5);
  });

  it("deloads after three misses in a row; a success resets the streak", () => {
    const miss = sets([5, 65], [4, 65], [3, 65]);
    let state: RunExerciseState = { ...LINEAR, weight_kg: 65 };

    state = run(state, miss);
    state = run(state, miss);

    expect(state.fail_streak).toBe(2);

    state = run(state, miss);

    expect(state).toMatchObject({ weight_kg: 57.5, fail_streak: 0 });

    const reset = run({ ...LINEAR, fail_streak: 2 }, sets([5, 60], [5, 60], [5, 60]));

    expect(reset.fail_streak).toBe(0);
  });
});

describe("double progression", () => {
  it("raises the rep target, then the weight at rep_max", () => {
    expect(run(DOUBLE, sets([10, 60], [10, 60], [9, 60])).reps).toBe(10);
    expect(run(DOUBLE, sets([12, 60], [12, 60], [12, 60]))).toMatchObject({
      weight_kg: 62.5,
      reps: 8,
    });

    const reps = { ...DOUBLE, progression: { ...DOUBLE.progression, increment_kg: 0 } };

    expect(run(reps, sets([12, 60], [12, 60], [12, 60]))).toMatchObject({
      weight_kg: 60,
      reps: 12,
    });
  });
});

describe("outcome", () => {
  it("is missed with fewer sets, met when heavier, absent when not logged", () => {
    expect(outcome(LINEAR, sets([5, 60], [5, 60]))).toBe("missed");
    expect(outcome(LINEAR, sets([5, 70], [5, 70], [5, 70]))).toBe("met");
    expect(outcome(LINEAR, [])).toBe("absent");
    expect(progressed(LINEAR, "absent", ON)).toEqual(LINEAR);
  });
});

describe("progressed edge cases", () => {
  it("takes the heaviest set as the first weight, without a raise", () => {
    const empty = { ...LINEAR, start_weight_kg: null, weight_kg: null };
    const next = progressed(empty, "met", { ...ON, heaviestKg: 55 });

    expect(next).toMatchObject({ weight_kg: 55, start_weight_kg: 55, last_lifted_kg: 55 });
  });

  it("changes only last_lifted_kg without progression or in a deload week", () => {
    const off = progressed(LINEAR, "met", { progressive: false, deload: false, heaviestKg: 62 });
    const deload = progressed(LINEAR, "met", { progressive: true, deload: true, heaviestKg: 62 });

    expect(off).toEqual({ ...LINEAR, last_lifted_kg: 62 });
    expect(deload).toEqual({ ...LINEAR, last_lifted_kg: 62 });
  });

  it("keeps bodyweight at 0", () => {
    const plank = { ...LINEAR, weight_kg: 0, start_weight_kg: 0 };

    expect(run(plank, sets([5, 0], [5, 0], [5, 0])).weight_kg).toBe(0);
  });
});

describe("start and summary", () => {
  it("starts from explicit, then last weights; double starts at rep_min", () => {
    const [squat, row] = startState(
      [LINEAR, { ...DOUBLE, reps: 12 }],
      [{ exercise_id: "barbell-squat", weight_kg: 80 }],
      [{ exercise_id: "seated-cable-rows", weight_kg: 40 }],
    );

    expect(squat).toMatchObject({ start_weight_kg: 80, weight_kg: 80 });
    expect(row).toMatchObject({ start_weight_kg: 40, reps: 8 });
  });

  it("sums volume and gains for main lifts only", () => {
    const summary = programSummary(
      [
        named({ ...LINEAR, last_lifted_kg: 97.5 }),
        named({ ...DOUBLE, main: false }),
        named({ ...LINEAR, exercise_id: "x", start_weight_kg: null }),
      ],
      [{ volume_kg: 1000 }, { volume_kg: 250.5 }],
    );

    expect(summary.volume_kg).toBe(1250.5);
    expect(summary.lifts).toMatchObject([{ gained_kg: 37.5 }, { gained_kg: null }]);
  });
});

describe("default rules and advanceRun", () => {
  it("gives legs +5 kg, others +2.5 kg, cardio none", () => {
    expect(defaultRule("strength", "legs")).toMatchObject({ increment_kg: 5 });
    expect(defaultRule("strength", "back")).toMatchObject({ increment_kg: 2.5 });
    expect(defaultRule("cardio", "cardio")).toEqual({ kind: "none" });
  });

  it("advanceRun counts once and sums the session volume", () => {
    const copy = {
      sessions_per_week: 3,
      weeks: 1,
      deload_week: null,
      deload_load_percent: 70,
      workouts: [{ title: "A", exercise_ids: ["barbell-squat"] }],
      sessions_done: 2,
      progressive: true,
    };

    const logged = [{ exercise_id: "barbell-squat", sets: sets([5, 60], [5, 60], [5, 60]) }];
    const result = advanceRun(copy, [LINEAR], logged);

    expect(result).toMatchObject({ sessions_done: 3, completed: true, volume_kg: 900 });
    expect(result.exercises[0]?.weight_kg).toBe(65);
  });
});

const WARMUP: LoggedSet = { reps: 2, weight_kg: 20, ...NONE, warmup: true };

describe("warm-up sets", () => {
  it("do not count as a failed work set", () => {
    const logged = [WARMUP, ...sets([5, 60], [5, 60], [5, 60])];

    expect(outcome(LINEAR, logged)).toBe("met");
    expect(run(LINEAR, logged).weight_kg).toBe(65);
  });

  it("do not count as a completed work set", () => {
    const logged = [WARMUP, WARMUP, ...sets([5, 60], [5, 60])];

    expect(outcome(LINEAR, logged)).toBe("missed");
  });

  it("alone leave the exercise absent and unchanged", () => {
    expect(outcome(LINEAR, [WARMUP, WARMUP, WARMUP])).toBe("absent");
    expect(volumeKg([WARMUP, ...sets([5, 60])])).toBe(300);
    expect(heaviest([{ ...WARMUP, weight_kg: 100 }, ...sets([5, 60])])).toBe(60);
  });
});
