import { describe, expect, it } from "vitest";

import { weekWindow } from "../src/domain/dates";
import type { VolumeSet } from "../src/domain/muscle-volume";
import { muscleVolume } from "../src/domain/muscle-volume";
import { countsAsSecondary, muscleOfSource, muscleWeights } from "../src/domain/muscles";

describe("muscleWeights", () => {
  it("takes the maximum per muscle", () => {
    expect(
      muscleWeights(
        [
          { muscle: "back", role: "primary" },
          { muscle: "back", role: "secondary" },
          { muscle: "biceps", role: "secondary" },
        ],
        "back",
      ),
    ).toEqual([
      { muscle: "back", weight: 1 },
      { muscle: "biceps", weight: 0.5 },
    ]);
  });

  it("falls back to a taxonomy group and maps core to abs", () => {
    expect(muscleWeights([], "chest")).toEqual([{ muscle: "chest", weight: 1 }]);
    expect(muscleWeights([], "core")).toEqual([{ muscle: "abs", weight: 1 }]);
  });

  it("does not guess for arms, legs or free text", () => {
    expect(muscleWeights([], "arms")).toEqual([]);
    expect(muscleWeights([], "legs")).toEqual([]);
    expect(muscleWeights([], "Arme")).toEqual([]);
  });
});

describe("source muscles", () => {
  it("maps middle back and lats onto back", () => {
    expect(muscleOfSource("middle back")).toBe("back");
    expect(muscleOfSource("lats")).toBe("back");
    expect(muscleOfSource("toString")).toBeUndefined();
  });

  it("drops stabilizers as secondary muscles", () => {
    expect(countsAsSecondary("calves")).toBe(false);
    expect(countsAsSecondary("triceps")).toBe(true);
  });
});

const BENCH: VolumeSet = {
  performed_on: "2026-12-28",
  reps: 5,
  weight_kg: 100,
  duration_s: null,
  muscles: [
    { muscle: "chest", role: "primary" },
    { muscle: "triceps", role: "secondary" },
  ],
  muscle_group: "chest",
};

describe("muscleVolume", () => {
  it("puts a set of ISO week 53 into the span of 2026-12-28", () => {
    const result = muscleVolume(weekWindow("2026-12-30", 2), [BENCH]);

    expect(result.weeks.at(-1)?.week_start).toBe("2026-12-28");
    expect(result.weeks.at(-1)?.muscles).toEqual([
      { muscle: "chest", sets: 1, direct_sets: 1, tonnage_kg: 500 },
      { muscle: "triceps", sets: 0.5, direct_sets: 0, tonnage_kg: 0 },
    ]);
  });

  it("averages from the first trained week without the current one", () => {
    const result = muscleVolume(weekWindow("2026-12-02", 4), [
      { ...BENCH, performed_on: "2026-11-16" },
      { ...BENCH, performed_on: "2026-11-17" },
      { ...BENCH, performed_on: "2026-11-24" },
      { ...BENCH, performed_on: "2026-12-01" },
    ]);

    expect(result.summary[0]).toEqual({
      muscle: "chest",
      current_sets: 1,
      average_sets: 1.5,
      weeks_averaged: 2,
    });
    expect(result.summary[4]).toEqual({
      muscle: "triceps",
      current_sets: 0.5,
      average_sets: 0.8,
      weeks_averaged: 2,
    });
  });
});

describe("muscleVolume edges", () => {
  it("has no average with one week and drops sets outside the spans", () => {
    const result = muscleVolume(weekWindow("2026-12-02", 1), [
      { ...BENCH, performed_on: "2026-12-01" },
      { ...BENCH, performed_on: "2026-11-01" },
    ]);

    expect(result.summary[0]).toEqual({
      muscle: "chest",
      current_sets: 1,
      average_sets: null,
      weeks_averaged: 0,
    });
  });

  it("has no average for a muscle without sets in the earlier weeks", () => {
    const result = muscleVolume(weekWindow("2026-12-02", 2), [
      { ...BENCH, performed_on: "2026-11-24", muscles: [], muscle_group: "legs" },
      { ...BENCH, performed_on: "2026-12-01" },
    ]);

    expect(result.summary[0]).toEqual({
      muscle: "chest",
      current_sets: 1,
      average_sets: null,
      weeks_averaged: 1,
    });
  });

  it("counts unassigned sets without starting the average", () => {
    const result = muscleVolume(weekWindow("2026-12-02", 2), [
      { ...BENCH, performed_on: "2026-12-01", muscles: [], muscle_group: "legs" },
    ]);

    expect(result.weeks.at(-1)?.unassigned_sets).toBe(1);
    expect(result.weeks.at(-1)?.muscles).toEqual([]);
  });
});
