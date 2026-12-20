import { describe, expect, it } from "vitest";

import type { Exercise } from "../src/exercise-types";
import type { ExerciseMuscle } from "../src/muscle-types";
import { expandCoarse } from "../src/domain/equipment";
import { exerciseMode, primaryMuscles, similarExercises } from "../src/domain/similar-exercises";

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

const BENCH = exercise("bench", "Bench Press", [
  { muscle: "chest", role: "primary" },
  { muscle: "triceps", role: "secondary" },
  { muscle: "shoulders", role: "secondary" },
]);

describe("exerciseMode", () => {
  it("separates reps, holds, cardio, and bike", () => {
    expect(exerciseMode(BENCH)).toBe("strength");
    expect(exerciseMode({ ...BENCH, measure: "time" })).toBe("time");
    expect(exerciseMode({ ...BENCH, kind: "cardio" })).toBe("cardio");
    expect(exerciseMode({ ...BENCH, kind: "bike" })).toBe("bike");
  });
});

describe("primaryMuscles", () => {
  it("reads the taxonomy and falls back to the coarse group", () => {
    expect(primaryMuscles(BENCH)).toEqual(["chest"]);
    expect(primaryMuscles(exercise("core", "Plank", [], { muscle_group: "core" }))).toEqual([
      "abs",
    ]);
    expect(primaryMuscles(exercise("arms", "Curl", [], { muscle_group: "arms" }))).toEqual([]);
  });
});

describe("similarExercises", () => {
  it("needs the same primary muscle and shape, and leaves the current and archived out", () => {
    const catalog = [
      BENCH,
      exercise("incline", "Incline Press", [{ muscle: "chest", role: "primary" }]),
      exercise("curl", "Curl", [{ muscle: "biceps", role: "primary" }]),
      exercise("hold", "Chest Hold", [{ muscle: "chest", role: "primary" }], { measure: "time" }),
      exercise("gone", "Old Press", [{ muscle: "chest", role: "primary" }], {
        archived_at: "2026-01-02T00:00:00.000Z",
      }),
    ];

    expect(similarExercises(BENCH, catalog, []).map((entry) => entry.exercise.id)).toEqual([
      "incline",
    ]);
  });
});

describe("similarExercises ranking", () => {
  it("ranks more shared secondary muscles first", () => {
    const catalog = [
      exercise("fly", "Fly", [{ muscle: "chest", role: "primary" }]),
      exercise("dip", "Dip", [
        { muscle: "chest", role: "primary" },
        { muscle: "triceps", role: "secondary" },
      ]),
      exercise("pushup", "Push-up", [
        { muscle: "chest", role: "primary" },
        { muscle: "triceps", role: "secondary" },
        { muscle: "shoulders", role: "secondary" },
      ]),
    ];

    expect(similarExercises(BENCH, catalog, []).map((entry) => entry.exercise.id)).toEqual([
      "pushup",
      "dip",
      "fly",
    ]);
  });

  it("puts used exercises before unused ones, the most recent first", () => {
    const catalog = [
      exercise("a", "A Press", [{ muscle: "chest", role: "primary" }]),
      exercise("b", "B Press", [{ muscle: "chest", role: "primary" }]),
      exercise("c", "C Press", [{ muscle: "chest", role: "primary" }]),
    ];

    const history = [
      { exercise_id: "a", last_used_on: "2026-11-01" },
      { exercise_id: "b", last_used_on: "2026-12-01" },
    ];

    const ranked = similarExercises(BENCH, catalog, history);

    expect(ranked.map((entry) => entry.exercise.id)).toEqual(["b", "a", "c"]);
    expect(ranked.map((entry) => entry.last_used_on)).toEqual(["2026-12-01", "2026-11-01", null]);
  });
});

describe("similarExercises equipment", () => {
  it("puts what the active gym can do first, then ranks as before", () => {
    const catalog = [
      exercise("bar", "Barbell Press", [{ muscle: "chest", role: "primary" }], {
        equipment: "barbell",
      }),
      exercise("bell", "Dumbbell Press", [{ muscle: "chest", role: "primary" }], {
        equipment: "dumbbell",
      }),
      exercise("push", "Push-up", [{ muscle: "chest", role: "primary" }], {
        equipment: "bodyweight",
      }),
    ];

    const ranked = similarExercises(BENCH, catalog, [], {
      available: expandCoarse(["dumbbell"]),
      allow: [],
      deny: [],
    });

    // The barbell press shares a secondary muscle but is not available; bodyweight always is.
    expect(ranked.map((entry) => entry.exercise.id)).toEqual(["bell", "push", "bar"]);
    expect(ranked.map((entry) => entry.available)).toEqual([true, true, false]);

    // Without an active gym equipment nothing is ranked down.
    expect(similarExercises(BENCH, catalog, []).map((entry) => entry.available)).toEqual([
      true,
      true,
      true,
    ]);
  });
});

describe("similarExercises ties", () => {
  it("breaks a full tie by name and id", () => {
    const catalog = [
      exercise("z", "Same", [{ muscle: "chest", role: "primary" }]),
      exercise("a", "Same", [{ muscle: "chest", role: "primary" }]),
      exercise("m", "Alpha", [{ muscle: "chest", role: "primary" }]),
    ];

    expect(similarExercises(BENCH, catalog, []).map((entry) => entry.exercise.id)).toEqual([
      "m",
      "a",
      "z",
    ]);
  });

  it("offers nothing for a cardio or bike exercise", () => {
    const cardio = exercise("run", "Run", [], { kind: "cardio" });
    const bike = exercise("bike", "Bike", [], { kind: "bike" });
    const catalog = [cardio, bike, BENCH];

    expect(similarExercises(cardio, catalog, [])).toEqual([]);
    expect(similarExercises(bike, catalog, [])).toEqual([]);
  });
});
