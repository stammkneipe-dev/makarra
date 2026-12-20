import { describe, expect, it } from "vitest";

import type { SeriesPlan, SeriesPreviewInput } from "../src/domain/plan-series";
import { planSeriesPreview, weekdayTarget } from "../src/domain/plan-series";

function plan(
  overrides: Partial<SeriesPlan> & { readonly id: string; readonly planned_on: string },
): SeriesPlan {
  return {
    origin_on: overrides.planned_on,
    origin_weekday: 3,
    status: "planned",
    updated_at: "2026-12-01T00:00:00.000Z",
    started_at: null,
    edited_at: null,
    program_session: null,
    exercise_ids: ["barbell-squat"],
    title: "Beine",
    ...overrides,
  };
}

function input(overrides: Partial<SeriesPreviewInput>): SeriesPreviewInput {
  return {
    today: "2026-12-02",
    weekStart: null,
    skipPlanIds: [],
    source: { kind: "routine", id: "t1", title: "Beine" },
    change: { kind: "weekdays", weekdays: [4] },
    oldWeekdays: [3],
    plans: [],
    handled: [],
    workoutCount: 0,
    scopeKey: "key",
    ...overrides,
  };
}

describe("weekdayTarget", () => {
  it("remaps by position and clamps a shorter list", () => {
    expect(weekdayTarget(3, [1, 3, 5], [2, 4, 6])).toBe(4);
    expect(weekdayTarget(5, [1, 3, 5], [2, 4])).toBe(4);
    expect(weekdayTarget(7, [1, 3, 5], [2, 4])).toBe(7);
  });
});

describe("plan series preview", () => {});

describe("keeps exceptions and marks a colliding target", () => {
  it("keeps exceptions and marks a colliding target", () => {
    const preview = planSeriesPreview(
      input({
        oldWeekdays: [3, 5],
        change: { kind: "weekdays", weekdays: [3] },
        plans: [
          plan({ id: "p1", planned_on: "2026-12-02" }),
          plan({ id: "p2", planned_on: "2026-12-04", origin_weekday: 5 }),
          plan({ id: "p3", planned_on: "2026-12-09", origin_weekday: 5, started_at: "x" }),
        ],
      }),
    );

    expect(preview.entries.find((entry) => entry.plan_id === "p2")).toMatchObject({
      action: "move",
      to_on: "2026-12-02",
    });
    expect(preview.entries.find((entry) => entry.plan_id === "p3")?.reason).toBe("started");
    expect(preview.conflicts.map((conflict) => conflict.plan_id)).toEqual(["p2"]);
  });
});

describe("skips explicitly and drops skipped plans from conflicts", () => {
  it("skips explicitly and drops skipped plans from conflicts", () => {
    const preview = planSeriesPreview(
      input({
        oldWeekdays: [3, 5],
        change: { kind: "weekdays", weekdays: [3] },
        skipPlanIds: ["p2"],
        plans: [
          plan({ id: "p1", planned_on: "2026-12-02" }),
          plan({ id: "p2", planned_on: "2026-12-04", origin_weekday: 5 }),
        ],
      }),
    );

    expect(preview.entries.find((entry) => entry.plan_id === "p2")?.action).toBe("skip");
    expect(preview.conflicts).toEqual([]);
    expect(preview.summary.skip).toBe(1);
  });
});

describe("binds the revision to week scope and skip ids", () => {
  it("binds the revision to week scope and skip ids", () => {
    const base = input({ plans: [plan({ id: "p1", planned_on: "2026-12-09" })] });
    const permanent = planSeriesPreview(base);
    const week = planSeriesPreview({ ...base, weekStart: "2026-12-07" });
    const skipped = planSeriesPreview({ ...base, skipPlanIds: ["p1"] });

    expect(week.revision).not.toBe(permanent.revision);
    expect(skipped.revision).not.toBe(permanent.revision);
    expect(permanent.summary.move).toBe(1);
  });
});
