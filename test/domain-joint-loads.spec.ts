import { describe, expect, it } from "vitest";

import { isExcludedFor, isReviewedGentleFor, jointLoadsOf } from "../src/domain/joint-loads";
import { gentlerAlternative, similarExercises } from "../src/domain/similar-exercises";
import type { Exercise } from "../src/exercise-types";
import type { ExerciseMuscle } from "../src/muscle-types";

function exercise(
  id: string,
  name: string,
  muscles: readonly ExerciseMuscle[],
  extra: Partial<Exercise> = {},
): Exercise {
  return {
    id,
    user_id: null,
    name,
    muscle_group: muscles[0]?.muscle ?? "chest",
    kind: "strength",
    video_url: null,
    name_de: null,
    instructions: [],
    instructions_de: [],
    image_count: 0,
    created_at: "2026-01-01T00:00:00.000Z",
    muscles,
    equipment: null,
    notes: null,
    archived_at: null,
    measure: "reps",
    ...extra,
  };
}

const SQUAT = exercise("barbell-squat", "Barbell Squat", [
  { muscle: "quads", role: "primary" },
  { muscle: "glutes", role: "secondary" },
]);

const BRIDGE = exercise("butt-lift-bridge", "Butt Lift (Bridge)", [
  { muscle: "glutes", role: "primary" },
  { muscle: "hamstrings", role: "secondary" },
]);

const PRESS = exercise("bench", "Bench Press", [{ muscle: "chest", role: "primary" }]);

describe("joint loads", () => {
  it("knows a reviewed load and leaves everything else uncovered", () => {
    expect(jointLoadsOf("barbell-squat")).toEqual([{ joint: "knee", load: "high" }]);
    expect(jointLoadsOf("bench")).toEqual([]);
  });

  it("excludes only for a marked joint with a high load", () => {
    expect(isExcludedFor(["knee"], "barbell-squat")).toBe(true);
    expect(isExcludedFor(["shoulder"], "barbell-squat")).toBe(false);
    expect(isExcludedFor(["knee"], "bench")).toBe(false);
    expect(isExcludedFor([], "barbell-squat")).toBe(false);
  });

  it("calls an exercise gentle only when every marked joint is reviewed low", () => {
    expect(isReviewedGentleFor(["knee"], "butt-lift-bridge")).toBe(true);
    expect(isReviewedGentleFor(["knee", "shoulder"], "butt-lift-bridge")).toBe(false);
    expect(isReviewedGentleFor(["knee"], "bench")).toBe(false);
    expect(isReviewedGentleFor([], "butt-lift-bridge")).toBe(false);
  });
});

describe("limitation-aware rankings", () => {
  it("offers a reviewed gentler alternative with a shared muscle", () => {
    expect(gentlerAlternative(SQUAT, [SQUAT, BRIDGE], ["knee"])?.id).toBe("butt-lift-bridge");
    expect(gentlerAlternative(SQUAT, [SQUAT, BRIDGE], [])).toBeUndefined();
    expect(gentlerAlternative(SQUAT, [SQUAT, BRIDGE], ["shoulder"])).toBeUndefined();
  });

  it("ranks a knee-loading swap candidate after a safe one", () => {
    const press = exercise("leg-press", "Leg Press", [{ muscle: "quads", role: "primary" }]);

    const extension = exercise("leg-extension", "Leg Extension", [
      { muscle: "quads", role: "primary" },
    ]);

    const ranked = similarExercises(press, [SQUAT, extension], [], undefined, ["knee"]);

    expect(ranked.map((entry) => entry.exercise.id)).toEqual(["leg-extension", "barbell-squat"]);
  });

  it("keeps the plain order without limitations", () => {
    const press = exercise("leg-press", "Leg Press", [{ muscle: "quads", role: "primary" }]);
    const ranked = similarExercises(SQUAT, [SQUAT, press], []);

    expect(ranked.map((entry) => entry.exercise.id)).toEqual(["leg-press"]);
  });

  it("still ranks an exercise without a shared primary muscle out", () => {
    expect(similarExercises(SQUAT, [SQUAT, PRESS], []).map((entry) => entry.exercise.id)).toEqual(
      [],
    );
  });
});
