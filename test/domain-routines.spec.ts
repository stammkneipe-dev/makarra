import { describe, expect, it } from "vitest";

import { isoWeekday } from "../src/domain/dates";
import type { Routine } from "../src/domain/routines";
import { routinePlans } from "../src/domain/routines";

const NONE = { duration_s: null, distance_m: null, level: null };

const ROUTINE: Routine = {
  id: "t1",
  title: "Ganzkörper A",
  weekdays: [1, 3, 5],
  weights: "progressive",
  paused: false,
  exercises: [
    {
      exercise_id: "barbell-squat",
      notes: null,
      sets: [
        { reps: 8, weight_kg: 50, rest_seconds: 120, ...NONE },
        { reps: 6, weight_kg: 55, rest_seconds: 150, ...NONE },
      ],
    },
    {
      exercise_id: "plank",
      notes: null,
      sets: [{ reps: 1, weight_kg: null, rest_seconds: 60, ...NONE }],
    },
    {
      exercise_id: "rowing-machine",
      notes: null,
      sets: [
        { reps: 1, weight_kg: null, rest_seconds: 0, duration_s: 300, distance_m: null, level: 4 },
      ],
    },
  ],
};

function days(routine: Routine, today: string, handled: readonly string[] = []): string[] {
  return routinePlans(today, routine, handled, []).map((plan) => plan.plannedOn);
}

describe("isoWeekday", () => {
  it("counts Monday as 1 and Sunday as 7", () => {
    expect(isoWeekday("2026-12-07")).toBe(1);
    expect(isoWeekday("2026-12-13")).toBe(7);
    expect(isoWeekday("2027-01-01")).toBe(5);
  });
});

describe("routinePlans", () => {
  it("plans each routine weekday from today through the next six days", () => {
    // Saturday 2026-12-05 to Friday 2026-12-11, across the ISO week boundary.
    expect(days(ROUTINE, "2026-12-05")).toEqual(["2026-12-07", "2026-12-09", "2026-12-11"]);
  });

  it("skips handled days and plans nothing for a paused or empty routine", () => {
    expect(days(ROUTINE, "2026-12-05", ["2026-12-09"])).toEqual(["2026-12-07", "2026-12-11"]);
    expect(days({ ...ROUTINE, paused: true }, "2026-12-05")).toEqual([]);
    expect(days({ ...ROUTINE, weekdays: [] }, "2026-12-05")).toEqual([]);
  });

  it("progressive sets every set to the last weight and keeps reps and rest", () => {
    const [plan] = routinePlans(
      "2026-12-07",
      ROUTINE,
      [],
      [{ exercise_id: "barbell-squat", weight_kg: 62.5 }],
    );

    expect(plan?.exercises[0]?.sets).toEqual([
      { reps: 8, weight_kg: 62.5, rest_seconds: 120, ...NONE },
      { reps: 6, weight_kg: 62.5, rest_seconds: 150, ...NONE },
    ]);
    expect(plan?.exercises[1]?.sets).toEqual([
      { reps: 1, weight_kg: null, rest_seconds: 60, ...NONE },
    ]);
  });
});

describe("routinePlans with cardio", () => {
  it("never applies a progressive weight to a cardio set", () => {
    const [plan] = routinePlans(
      "2026-12-07",
      ROUTINE,
      [],
      [{ exercise_id: "rowing-machine", weight_kg: 40 }],
    );

    expect(plan?.exercises[2]?.sets).toEqual([
      { reps: 1, weight_kg: null, rest_seconds: 0, duration_s: 300, distance_m: null, level: 4 },
    ]);
  });

  it("fixed keeps the template weights", () => {
    const fixed: Routine = { ...ROUTINE, weights: "fixed" };

    const [plan] = routinePlans(
      "2026-12-07",
      fixed,
      [],
      [{ exercise_id: "barbell-squat", weight_kg: 80 }],
    );

    expect(plan?.exercises[0]?.sets.map((set) => set.weight_kg)).toEqual([50, 55]);
  });
});
