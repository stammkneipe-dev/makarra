import { describe, expect, it } from "vitest";

import {
  berlinToday,
  daysBetween,
  isoWeekEnd,
  isoWeekStart,
  weekWindow,
} from "../src/domain/dates";
import { personalBest } from "../src/domain/personal-best";
import { suggestProgression } from "../src/domain/progression";
import { bodyweightTrend } from "../src/domain/trend";
import type { TrendPoint } from "../src/trend-types";
import type { SetSnapshot } from "../src/types";

function set(
  sessionId: string,
  performedOn: string,
  setNumber: number,
  reps: number,
  weightKg: number,
): SetSnapshot {
  return {
    session_id: sessionId,
    performed_on: performedOn,
    set_number: setNumber,
    reps,
    weight_kg: weightKg,
    duration_s: null,
  };
}

function point(id: string, measuredOn: string, weightKg: number): TrendPoint {
  return { id, measured_on: measuredOn, weight_kg: weightKg, notes: null };
}

describe("berlinToday", () => {
  it("returns the Berlin calendar date while UTC is still on the previous year", () => {
    expect(berlinToday(Date.UTC(2025, 11, 31, 23, 30))).toBe("2026-01-01");
  });

  it("accounts for the two-hour summer offset", () => {
    expect(berlinToday(Date.UTC(2026, 5, 30, 22, 30))).toBe("2026-07-01");
  });
});

describe("iso weeks", () => {
  it("finds the Monday and Sunday when the week crosses the year boundary", () => {
    expect(isoWeekStart("2026-01-01")).toBe("2025-12-29");
    expect(isoWeekEnd("2026-01-01")).toBe("2026-01-04");
  });

  it("treats a January Sunday as the end of the week that began in December", () => {
    expect(isoWeekStart("2023-01-01")).toBe("2022-12-26");
    expect(isoWeekEnd("2023-01-01")).toBe("2023-01-01");
  });

  it("returns the date itself when it is a Monday", () => {
    expect(isoWeekStart("2026-01-05")).toBe("2026-01-05");
  });

  it("counts whole days across a year boundary", () => {
    expect(daysBetween("2025-12-28", "2026-01-04")).toBe(7);
  });
});

describe("weekWindow", () => {
  it("ends with the week containing today and reaches back across a year boundary", () => {
    const spans = weekWindow("2026-01-01", 8);

    expect(spans).toHaveLength(8);
    expect(spans[0]).toEqual({ week_start: "2025-11-10", week_end: "2025-11-16" });
    expect(spans.at(-1)).toEqual({ week_start: "2025-12-29", week_end: "2026-01-04" });
  });

  it("returns a single span for one week", () => {
    expect(weekWindow("2026-03-15", 1)).toEqual([
      { week_start: "2026-03-09", week_end: "2026-03-15" },
    ]);
  });

  it("rejects zero weeks", () => {
    expect(() => weekWindow("2026-01-01", 0)).toThrow(RangeError);
  });
});

describe("personalBest best_weight", () => {
  it("returns all nulls when nothing is logged", () => {
    expect(personalBest("squat", [])).toEqual({
      exercise_id: "squat",
      best_weight: null,
      best_reps: null,
      best_epley: null,
      best_duration: null,
    });
  });

  it("breaks a best-weight tie on higher reps", () => {
    const lighterReps = set("a", "2026-01-12", 1, 8, 100);
    const heavierReps = set("b", "2026-01-12", 1, 10, 100);

    expect(personalBest("squat", [lighterReps, heavierReps]).best_weight).toEqual(heavierReps);
  });

  it("breaks a full best-weight tie by the later date", () => {
    const earlier = set("a", "2026-01-05", 1, 8, 100);
    const later = set("b", "2026-01-12", 1, 8, 100);

    expect(personalBest("squat", [earlier, later]).best_weight).toEqual(later);
  });
});

describe("personalBest best_reps", () => {
  it("breaks a best-reps tie on higher weight", () => {
    const lighter = set("a", "2026-01-12", 1, 10, 100);
    const heavier = set("b", "2026-01-12", 1, 10, 102.5);

    expect(personalBest("squat", [lighter, heavier]).best_reps).toEqual(heavier);
  });

  it("breaks a full best-reps tie by the later date", () => {
    const earlier = set("a", "2026-01-05", 1, 10, 102.5);
    const later = set("b", "2026-01-12", 1, 10, 102.5);

    expect(personalBest("squat", [earlier, later]).best_reps).toEqual(later);
  });
});

describe("personalBest best_epley", () => {
  it("keeps reps 1..12 and ignores everything else", () => {
    const mid = set("a", "2026-01-05", 1, 5, 100);
    const tooManyReps = set("b", "2026-01-12", 1, 15, 140);
    const singleRep = set("c", "2026-01-19", 1, 1, 200);
    const best = personalBest("squat", [mid, tooManyReps, singleRep]);

    expect(best.best_epley).toEqual({ ...singleRep, epley_1rm: 206.67 });
  });

  it("breaks an epley tie on the later date", () => {
    // 110 kg x 6 and 120 kg x 3 both estimate 132.00.
    const earlier = set("a", "2026-01-20", 1, 6, 110);
    const later = set("b", "2026-02-02", 1, 3, 120);
    const best = personalBest("squat", [earlier, later]);

    expect(best.best_epley).toEqual({ ...later, epley_1rm: 132 });
  });

  it("picks the three bests independently from one history", () => {
    const eightReps = set("a", "2026-01-05", 1, 8, 100);
    const twelveReps = set("b", "2026-01-12", 1, 12, 100);
    const heaviest = set("c", "2026-01-19", 1, 10, 102.5);
    const best = personalBest("squat", [eightReps, twelveReps, heaviest]);

    expect(best.best_weight).toEqual(heaviest);
    expect(best.best_reps).toEqual(twelveReps);
    expect(best.best_epley).toEqual({ ...twelveReps, epley_1rm: 140 });
  });
});

describe("suggestProgression no_history", () => {
  it("suggests 3 sets of 8 without history", () => {
    expect(suggestProgression([])).toEqual({ kind: "no_history", sets: 3, reps: 8 });
  });
});

describe("suggestProgression add_weight", () => {
  it("suggests adding weight when every set reached 12 reps", () => {
    const sets = [
      set("a", "2026-01-12", 1, 12, 100),
      set("a", "2026-01-12", 2, 12, 100),
      set("a", "2026-01-12", 3, 13, 100),
    ];

    expect(suggestProgression(sets)).toEqual({
      kind: "add_weight",
      weight_kg: 102.5,
      reps: 8,
      sets: 3,
    });
  });

  it("treats weights under 0.001 kg apart as the same weight", () => {
    const sets = [set("a", "2026-01-12", 1, 12, 100), set("a", "2026-01-12", 2, 12, 100.0009)];

    expect(suggestProgression(sets)).toEqual({
      kind: "add_weight",
      weight_kg: 102.5,
      reps: 8,
      sets: 2,
    });
  });
});

describe("suggestProgression add_reps and repeat", () => {
  it("suggests one more rep per lagging set, keeping 12-rep sets", () => {
    const sets = [
      set("a", "2026-01-12", 2, 8, 100),
      set("a", "2026-01-12", 1, 12, 100),
      set("a", "2026-01-12", 3, 11, 100),
    ];

    expect(suggestProgression(sets)).toEqual({
      kind: "add_reps",
      weight_kg: 100,
      targets: [
        { set_number: 1, reps: 12 },
        { set_number: 2, reps: 9 },
        { set_number: 3, reps: 12 },
      ],
    });
  });

  it("suggests repeating the sets when the weights are mixed", () => {
    const sets = [set("a", "2026-01-12", 1, 8, 100), set("a", "2026-01-12", 2, 8, 102.5)];

    expect(suggestProgression(sets)).toEqual({
      kind: "repeat",
      sets: [
        { set_number: 1, reps: 8, weight_kg: 100 },
        { set_number: 2, reps: 8, weight_kg: 102.5 },
      ],
    });
  });
});

describe("bodyweightTrend slope", () => {
  it("computes the deltas and the hand-computed weekly slope", () => {
    // Days 0, 3, 7, 10 against 80.5, 80, 79.5, 79 kg:
    // slope per day = -8.5 / 58, per week = -59.5 / 58 = -1.0258..., rounds to -1.026.
    const points = [
      point("p1", "2026-06-01", 80.5),
      point("p2", "2026-06-04", 80),
      point("p3", "2026-06-08", 79.5),
      point("p4", "2026-06-11", 79),
    ];

    expect(bodyweightTrend("2026-06-01", "2026-11-30", points)).toEqual({
      from: "2026-06-01",
      to: "2026-11-30",
      points,
      latest: points.at(-1),
      delta_kg: -0.5,
      window_delta_kg: -1.5,
      slope_kg_per_week: -1.026,
    });
  });

  it("nulls the slope when fewer than two distinct dates exist", () => {
    const points = [point("p1", "2026-06-01", 80), point("p2", "2026-06-01", 80.5)];
    const trend = bodyweightTrend("2026-06-01", "2026-06-30", points);

    expect(trend.slope_kg_per_week).toBeNull();
    expect(trend.delta_kg).toBe(0.5);
    expect(trend.window_delta_kg).toBe(0.5);
  });
});

describe("bodyweightTrend edges", () => {
  it("nulls the deltas without a previous point and slopes without a span", () => {
    const single = point("p1", "2026-06-01", 80);
    const trend = bodyweightTrend("2026-06-01", "2026-06-30", [single]);

    expect(trend.latest).toEqual(single);
    expect(trend.delta_kg).toBeNull();
    expect(trend.window_delta_kg).toBe(0);
    expect(trend.slope_kg_per_week).toBeNull();
  });

  it("returns an empty trend when no points exist", () => {
    expect(bodyweightTrend("2026-06-01", "2026-06-30", [])).toEqual({
      from: "2026-06-01",
      to: "2026-06-30",
      points: [],
      latest: null,
      delta_kg: null,
      window_delta_kg: null,
      slope_kg_per_week: null,
    });
  });
});
