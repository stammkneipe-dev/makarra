import { describe, expect, it } from "vitest";

import { bestEstimate, epleyOneRepMax, setTonnage } from "../src/domain/one-rep-max";
import { personalBest } from "../src/domain/personal-best";

describe("epleyOneRepMax", () => {
  it("estimates 100 kg x 5 as 116.67", () => {
    expect(epleyOneRepMax(100, 5)).toBe(116.67);
  });

  it("gives no estimate above 12 reps or without load", () => {
    expect(epleyOneRepMax(100, 13)).toBeNull();
    expect(epleyOneRepMax(0, 5)).toBeNull();
  });
});

describe("bestEstimate", () => {
  it("keeps the lower set number on a tie", () => {
    const best = bestEstimate([
      { set_number: 1, reps: 1, weight_kg: 50 },
      { set_number: 2, reps: 6, weight_kg: 70 },
      { set_number: 3, reps: 6, weight_kg: 70 },
    ]);

    expect(best).toEqual({ e1rm_kg: 84, set_number: 2, reps: 6, weight_kg: 70 });
  });

  it("is null without an estimable set", () => {
    expect(bestEstimate([{ set_number: 1, reps: 20, weight_kg: 40 }])).toBeNull();
  });
});

describe("setTonnage", () => {
  it("multiplies reps and weight", () => {
    expect(setTonnage({ reps: 8, weight_kg: 60, duration_s: null })).toBe(480);
  });
});

describe("personalBest with bodyweight sets", () => {
  it("reports no epley best when every set has 0 kg", () => {
    const best = personalBest("push-up", [
      {
        session_id: "s1",
        performed_on: "2026-12-01",
        set_number: 1,
        reps: 10,
        weight_kg: 0,
        duration_s: null,
      },
    ]);

    expect(best.best_epley).toBeNull();
  });
});
