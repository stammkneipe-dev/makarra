import { describe, expect, it } from "vitest";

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
