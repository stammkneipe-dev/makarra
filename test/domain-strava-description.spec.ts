import { describe, expect, it } from "vitest";
import { describeStravaWorkout } from "../src/domain/strava-description";
import type { SetEntry } from "../src/types";

function set(overrides: Partial<SetEntry> = {}): SetEntry {
  return {
    id: "set-marker",
    set_number: 1,
    reps: 8,
    weight_kg: 60,
    duration_s: null,
    distance_m: null,
    level: 9,
    warmup: false,
    set_type: "normal",
    rpe: 8,
    rir: 2,
    ...overrides,
  };
}

const bench = {
  exercise_id: "bench",
  exercise_display_name: "Bankdrücken",
  exercise_measure: "reps" as const,
  sets: [set(), set(), set({ reps: 6, weight_kg: 70, id: "other" })],
};

describe("describeStravaWorkout", () => {
  it("lists work sets and primary muscles, never notes, ids or effort", () => {
    const text = describeStravaWorkout([bench], { bench: "strength" }, { bench: ["chest"] }, "de");

    expect(text).toBe("Bankdrücken\n2 × 60 kg × 8\n70 kg × 6\n\nMuskeln: Brust");
    expect(text).not.toContain("set-marker");
    expect(text).not.toContain("rpe");
    expect(text).not.toContain("bench");
  });

  it("returns null when there is no work set", () => {
    expect(
      describeStravaWorkout([{ ...bench, sets: [] }], { bench: "strength" }, {}, "en"),
    ).toBeNull();
  });
});
