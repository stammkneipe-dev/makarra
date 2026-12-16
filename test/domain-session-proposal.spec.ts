import { describe, expect, it } from "vitest";

import type { Exercise } from "../src/exercise-types";
import type { ExerciseMuscle } from "../src/muscle-types";
import { proposeSession } from "../src/domain/session-proposal";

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

const INCLINE = exercise("incline", "Incline Press", [
  { muscle: "chest", role: "primary" },
  { muscle: "shoulders", role: "secondary" },
]);

const FLY = exercise("fly", "Fly", [{ muscle: "chest", role: "primary" }]);

const ROW = exercise("row", "Row", [
  { muscle: "back", role: "primary" },
  { muscle: "biceps", role: "secondary" },
]);

const PULLDOWN = exercise("pulldown", "Pulldown", [{ muscle: "back", role: "primary" }]);

const CURL = exercise("curl", "Curl", [{ muscle: "biceps", role: "primary" }]);

const SQUAT = exercise("squat", "Squat", [
  { muscle: "quads", role: "primary" },
  { muscle: "glutes", role: "secondary" },
]);

const CALF = exercise("calf", "Calf Raise", [{ muscle: "calves", role: "primary" }]);

const PLANK = exercise("plank", "Plank", [{ muscle: "abs", role: "primary" }]);

function ids(entries: readonly { readonly exercise: Readonly<Exercise> }[]): string[] {
  return entries.map((entry) => entry.exercise.id);
}

describe("proposeSession", () => {
  it("takes one exercise for every tapped muscle first", () => {
    const proposal = proposeSession(
      ["chest", "back", "quads"],
      [BENCH, INCLINE, FLY, ROW, PULLDOWN, SQUAT, CURL],
      [],
      3,
    );

    expect(ids(proposal)).toEqual(["bench", "pulldown", "squat"]);
    expect(proposal[0]?.matched_muscles).toEqual(["chest"]);
  });

  it("keeps one exercise per tapped muscle in taxonomy order, not tap order", () => {
    const proposal = proposeSession(["quads", "chest"], [BENCH, INCLINE, SQUAT, CALF], [], 2);

    expect(ids(proposal)).toEqual(["bench", "squat"]);
  });

  it("leaves archived, cardio, bike, and unrelated exercises out", () => {
    const catalog = [
      BENCH,
      exercise("gone", "Old Press", [{ muscle: "chest", role: "primary" }], {
        archived_at: "2026-01-02T00:00:00.000Z",
      }),
      exercise("cardio", "Rowing Sprint", [{ muscle: "chest", role: "primary" }], {
        kind: "cardio",
      }),
      exercise("bike", "Bike", [], { kind: "bike", muscle_group: "cardio" }),
      CURL,
    ];

    expect(ids(proposeSession(["chest"], catalog, [], 5))).toEqual(["bench"]);
  });
});

describe("proposeSession history", () => {
  it("prefers an exercise used before, most recent first, among equal matches", () => {
    const history = [
      { exercise_id: "incline", last_used_on: "2026-12-10" },
      { exercise_id: "bench", last_used_on: "2026-12-01" },
      { exercise_id: "fly", last_used_on: "2026-11-01" },
    ];

    expect(ids(proposeSession(["chest"], [BENCH, INCLINE, FLY], history, 3))).toEqual([
      "incline",
      "bench",
      "fly",
    ]);
    expect(proposeSession(["chest"], [BENCH, INCLINE, FLY], history, 3)[0]?.last_used_on).toBe(
      "2026-12-10",
    );
  });
});

describe("proposeSession fill", () => {
  it("ranks a primary match above a secondary one", () => {
    const triceps = exercise("triceps", "Triceps Extension", [
      { muscle: "triceps", role: "primary" },
      { muscle: "chest", role: "secondary" },
    ]);

    expect(ids(proposeSession(["chest"], [triceps, FLY], [], 2))).toEqual(["fly", "triceps"]);
    expect(proposeSession(["chest"], [triceps], [], 1)[0]?.matched_muscles).toEqual(["chest"]);
  });

  it("spreads the fill across primary muscles before a third of the same", () => {
    const proposal = proposeSession(["chest", "back"], [BENCH, INCLINE, FLY, ROW, PULLDOWN], [], 4);

    expect(ids(proposal)).toEqual(["bench", "pulldown", "fly", "row"]);
  });

  it("fills with a third of one muscle when nothing else is left", () => {
    expect(ids(proposeSession(["chest"], [BENCH, INCLINE, FLY], [], 3))).toEqual([
      "bench",
      "fly",
      "incline",
    ]);
  });

  it("honours the limit and never repeats an exercise", () => {
    const proposal = proposeSession(["chest", "back", "abs"], [BENCH, ROW, PLANK, FLY], [], 2);

    expect(proposal).toHaveLength(2);
    expect(new Set(ids(proposal)).size).toBe(2);
  });

  it("returns nothing for a selection the catalog does not train", () => {
    expect(proposeSession(["calves"], [BENCH, ROW], [], 5)).toEqual([]);
  });
});

describe("proposeSession kinds", () => {
  it("counts a hold as workout work", () => {
    const hold = exercise("hold", "Wall Sit", [{ muscle: "quads", role: "primary" }], {
      measure: "time",
    });

    expect(ids(proposeSession(["quads"], [hold], [], 1))).toEqual(["hold"]);
  });
});
