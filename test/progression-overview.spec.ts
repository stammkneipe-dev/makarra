import { describe, expect, it } from "vitest";
import type { WindowSet } from "../src/domain/progression-overview";
import { progressionOverview } from "../src/domain/progression-overview";

function row(
  exerciseId: string,
  sessionId: string,
  performedOn: string,
  createdAt: string,
  lift: readonly [number, number, number],
): WindowSet {
  const [setNumber, reps, weightKg] = lift;

  return {
    exercise_id: exerciseId,
    exercise_name: exerciseId,
    exercise_name_de: null,
    exercise_display_name: exerciseId,
    muscle_group: "legs",
    session_id: sessionId,
    performed_on: performedOn,
    created_at: createdAt,
    set_number: setNumber,
    reps,
    weight_kg: weightKg,
    duration_s: null,
  };
}

describe("progressionOverview", () => {
  it("takes the later-created session as latest when two share a date", () => {
    const [summary] = progressionOverview([
      row("squat", "late", "2026-11-30", "2026-11-30T18:00:00.000Z", [1, 12, 80]),
      row("squat", "early", "2026-11-30", "2026-11-30T08:00:00.000Z", [1, 5, 90]),
    ]);

    expect(summary).toMatchObject({
      last_best: { weight_kg: 80, reps: 12 },
      first_best_in_window: { weight_kg: 90, reps: 5 },
      sessions_in_window: 2,
      suggestion: { kind: "add_weight", weight_kg: 82.5 },
    });
  });

  it("breaks a weight tie by reps and orders equal dates by exercise id", () => {
    const summaries = progressionOverview([
      row("squat", "s1", "2026-11-30", "t", [1, 6, 80]),
      row("squat", "s1", "2026-11-30", "t", [2, 9, 80]),
      row("bench", "s1", "2026-11-30", "t", [3, 8, 60]),
    ]);

    expect(summaries).toMatchObject([
      { exercise_id: "bench" },
      { exercise_id: "squat", last_best: { weight_kg: 80, reps: 9 } },
    ]);
  });

  it("returns nothing without sets", () => {
    expect(progressionOverview([])).toEqual([]);
  });
});
