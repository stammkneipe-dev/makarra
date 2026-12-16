import { describe, expect, it } from "vitest";
import { heatLevel, trainingDays } from "../src/domain/heatmap";
import { milestones, trainingStreaks } from "../src/domain/milestones";
import type { DayCount } from "../src/domain/weeks";
import type { Milestone, TrainingDay } from "../src/types";

function day(
  performed_on: string,
  type: DayCount["type"],
  n: number,
  minutes = 0,
  distance_m = 0,
): DayCount {
  return { performed_on, type, n, minutes, distance_m };
}

describe("training days", () => {
  it("groups one date's sessions by type, oldest first", () => {
    const days = trainingDays([
      day("2026-03-02", "strength", 1, 45),
      day("2026-03-02", "bike", 1, 30, 15_000),
      day("2026-03-01", "swim", 2, 40, 1200),
    ]);

    expect(days.map((entry: Readonly<TrainingDay>) => entry.performed_on)).toEqual([
      "2026-03-01",
      "2026-03-02",
    ]);
    expect(days[1]).toEqual({
      performed_on: "2026-03-02",
      sessions: 2,
      strength_sessions: 1,
      bike_sessions: 1,
      swim_sessions: 0,
      minutes: 75,
      distance_m: 15_000,
      level: 2,
    });
  });

  it("has no day for a rest day and caps the level at four", () => {
    expect(trainingDays([])).toEqual([]);
    expect([0, 1, 2, 3, 4, 9].map((sessions) => heatLevel(sessions))).toEqual([0, 1, 2, 3, 4, 4]);
  });
});

describe("milestones", () => {
  it("marks the session ladder by the total of every type", () => {
    const list = milestones(
      [day("2026-03-02", "strength", 6), day("2026-03-03", "bike", 4)],
      "2026-03-03",
    );

    const sessions = list.filter((step: Readonly<Milestone>) => step.kind === "sessions");

    expect(
      sessions
        .filter((step: Readonly<Milestone>) => step.achieved)
        .map((step: Readonly<Milestone>) => step.threshold),
    ).toEqual([10]);
    expect(sessions.every((step: Readonly<Milestone>) => step.value === 10)).toBe(true);
  });

  it("keeps a streak alive until a full rest day", () => {
    const days = ["2026-03-01", "2026-03-02", "2026-03-03"].map((date) => day(date, "strength", 1));

    expect(trainingStreaks(days, "2026-03-03")).toEqual({ current: 3, longest: 3 });
    // Today is still open: the streak counts through it until it is trained.
    expect(trainingStreaks(days, "2026-03-04")).toEqual({ current: 3, longest: 3 });
    // A full rest day breaks it.
    expect(trainingStreaks(days, "2026-03-05")).toEqual({ current: 0, longest: 3 });
  });

  it("counts a run across a month boundary and reports the longest, not the last", () => {
    const days = ["2026-02-27", "2026-02-28", "2026-03-01", "2026-03-02", "2026-03-05"].map(
      (date) => day(date, "strength", 1),
    );

    expect(trainingStreaks(days, "2026-03-03")).toEqual({ current: 4, longest: 4 });

    const streak = milestones(days, "2026-03-03").filter(
      (step: Readonly<Milestone>) => step.kind === "streak",
    );

    expect(
      streak
        .filter((step: Readonly<Milestone>) => step.achieved)
        .map((step: Readonly<Milestone>) => step.threshold),
    ).toEqual([3]);
  });
});
