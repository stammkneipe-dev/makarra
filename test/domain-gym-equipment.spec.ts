import { describe, expect, it } from "vitest";

import {
  applyCoarsePatch,
  coarseList,
  EQUIPMENT_IDS,
  equipmentGroup,
  expandCoarse,
  needsMet,
} from "../src/domain/equipment";
import { exerciseNeeds, ruleNeeds } from "../src/domain/exercise-needs";
import { EXERCISE_NEEDS_OVERRIDES } from "../src/domain/exercise-needs-overrides";
import type { GymWeights } from "../src/domain/gym-weights";
import { weightLadder, weightsFor } from "../src/domain/gym-weights";
import { gymHas, gymShows } from "../src/domain/gyms";
import { suggestProgression } from "../src/domain/progression";
import { nextEquipment } from "../src/services/gyms";
import type { NeedsSource } from "../src/domain/exercise-needs";
import type { ExerciseEquipment, SetSnapshot } from "../src/types";

function catalog(id: string, name: string, equipment: ExerciseEquipment | null): NeedsSource {
  return { id, user_id: null, name, equipment };
}

function work(reps: number, weightKg: number, setNumber: number): SetSnapshot {
  return {
    weight_kg: weightKg,
    reps,
    duration_s: null,
    performed_on: "2026-12-01",
    session_id: "s",
    set_number: setNumber,
  };
}

describe("equipment list", () => {
  it("has 36 stable ids in six groups", () => {
    expect(EQUIPMENT_IDS).toHaveLength(36);
    expect(new Set(EQUIPMENT_IDS.map((id) => equipmentGroup(id)))).toEqual(
      new Set(["free_weights", "benches_racks", "bodyweight", "cables", "machines", "misc"]),
    );
  });

  it("expands old coarse values to a sensible fine set and back", () => {
    const machines = expandCoarse(["machine"]);

    expect(machines).toEqual([
      "butterfly",
      "reverse_butterfly",
      "leg_extension",
      "leg_curl",
      "leg_press",
      "chest_press",
      "smith_machine",
      "other_machines",
    ]);
    expect(expandCoarse(["barbell"])).toContain("bench_press_rack");
    expect(expandCoarse(["bodyweight"])).toEqual([]);
    expect(coarseList(expandCoarse(["barbell", "cable", "band"]), true)).toEqual([
      "barbell",
      "cable",
      "bodyweight",
      "band",
    ]);
  });
});

describe("equipment from old apps", () => {
  it("keeps benches when an old app patches the coarse list", () => {
    const detail = applyCoarsePatch(["dumbbells", "flat_bench", "leg_press"], ["dumbbell"]);

    expect(detail).toEqual(["dumbbells", "flat_bench"]);
    expect(applyCoarsePatch(["dumbbells"], ["dumbbell", "kettlebell"])).toEqual([
      "dumbbells",
      "kettlebells",
    ]);
  });

  it("derives the coarse list from detail and keeps bodyweight", () => {
    expect(
      nextEquipment(
        { equipment: ["bodyweight"], equipment_detail: [] },
        { equipment_detail: ["lat_pulldown", "flat_bench"] },
      ),
    ).toEqual({
      equipment_detail: ["flat_bench", "lat_pulldown"],
      equipment: ["cable", "bodyweight"],
    });
  });
});

describe("exercise needs", () => {
  it("maps the common lifts to their specific equipment", () => {
    expect(ruleNeeds("Barbell Bench Press - Medium Grip", "barbell")).toMatchObject({
      kind: "mapped",
      needs: [["barbell"], ["bench_press_rack", "flat_bench", "adjustable_bench"]],
    });
    expect(ruleNeeds("Wide-Grip Lat Pulldown", "cable")).toMatchObject({
      needs: [["lat_pulldown"]],
    });
    expect(ruleNeeds("Leg Press", "machine")).toMatchObject({ needs: [["leg_press"]] });
    expect(ruleNeeds("Pullups", "bodyweight")).toMatchObject({ needs: [["pull_up_bar"]] });
    expect(ruleNeeds("Pushups", "bodyweight")).toMatchObject({ needs: [] });
    expect(ruleNeeds("Tire Flip", "other")).toEqual({ kind: "unmapped" });
  });

  it("lets the override table win and own exercises fall back to their coarse value", () => {
    expect(
      exerciseNeeds(catalog("hack-squat", "Hack Squat", "machine"), EXERCISE_NEEDS_OVERRIDES),
    ).toEqual({
      kind: "mapped",
      needs: [["other_machines", "leg_press"]],
      confidence: "override",
    });

    const own: NeedsSource = { id: "x", user_id: "u", name: "Mein Rudern", equipment: "cable" };

    expect(exerciseNeeds(own, {})).toMatchObject({
      needs: [["lat_pulldown", "cable", "cable_crossover", "cable_row"]],
    });
    expect(needsMet([["cable_row"]], ["cable_row", "dumbbells"])).toBe(true);
    expect(needsMet([["barbell"], ["squat_rack"]], ["barbell"])).toBe(false);
  });
});

describe("gym filter", () => {
  const bench = catalog(
    "barbell-bench-press-medium-grip",
    "Barbell Bench Press - Medium Grip",
    "barbell",
  );

  const filter = { available: expandCoarse(["dumbbell"]), allow: [], deny: [] };

  it("hides what the gym lacks, keeps own exercises, honours allow and deny", () => {
    expect(gymShows(bench, filter)).toBe(false);
    expect(gymShows(bench, { ...filter, allow: [bench.id] })).toBe(true);

    const curl = catalog("dumbbell-bicep-curl", "Dumbbell Bicep Curl", "dumbbell");

    expect(gymShows(curl, filter)).toBe(true);
    expect(gymShows(curl, { ...filter, deny: [curl.id] })).toBe(false);

    const own: NeedsSource = { id: "own", user_id: "u", name: "Langhantel", equipment: "barbell" };

    expect(gymShows(own, filter)).toBe(true);
    expect(gymHas(own, filter)).toBe(false);
    expect(gymShows(own, { ...filter, deny: ["own"] })).toBe(false);
  });

  it("shows everything without a saved list", () => {
    expect(gymShows(bench, { available: undefined, allow: [], deny: [] })).toBe(true);
  });
});

describe("available weights", () => {
  it("builds the ladder from several ranges without drift", () => {
    expect(
      weightLadder([
        { min_kg: 1, max_kg: 4, step_kg: 1 },
        { min_kg: 4, max_kg: 9, step_kg: 2.5 },
      ]),
    ).toEqual([1, 2, 3, 4, 6.5, 9]);
    expect(weightLadder([{ min_kg: 0.1, max_kg: 0.3, step_kg: 0.1 }])).toEqual([0.1, 0.2, 0.3]);
  });

  it("prefers an exercise entry, then the first equipment of the needs", () => {
    const weights: readonly GymWeights[] = [
      { equipment: "dumbbells", exercise_id: null, ranges: [{ min_kg: 2, max_kg: 4, step_kg: 2 }] },
      {
        equipment: "cable",
        exercise_id: "face-pull",
        ranges: [{ min_kg: 5, max_kg: 5, step_kg: 1 }],
      },
    ];

    expect(weightsFor("face-pull", [["cable"]], weights)).toEqual([
      { min_kg: 5, max_kg: 5, step_kg: 1 },
    ]);
    expect(weightsFor("curl", [["dumbbells"]], weights)).toEqual([
      { min_kg: 2, max_kg: 4, step_kg: 2 },
    ]);
    expect(weightsFor("row", [["cable"]], weights)).toBeUndefined();
  });
});

describe("progression with available weights", () => {
  const done = [work(12, 20, 1), work(12, 20, 2), work(12, 20, 3)];

  it("keeps the fixed 2.5 kg step without a ladder", () => {
    expect(suggestProgression(done)).toEqual({
      kind: "add_weight",
      weight_kg: 22.5,
      reps: 8,
      sets: 3,
    });
  });

  it("picks the heaviest load at most 2.5 kg above", () => {
    expect(suggestProgression(done, [18, 20, 21, 22, 24])).toEqual({
      kind: "add_weight",
      weight_kg: 22,
      reps: 8,
      sets: 3,
    });
  });

  it("asks for 15 reps before a big jump", () => {
    const ladder = [10, 20, 30];

    expect(suggestProgression(done, ladder)).toEqual({
      kind: "add_reps",
      weight_kg: 20,
      targets: [
        { set_number: 1, reps: 13 },
        { set_number: 2, reps: 13 },
        { set_number: 3, reps: 13 },
      ],
    });

    const earned = [work(15, 20, 1), work(15, 20, 2)];

    expect(suggestProgression(earned, ladder)).toEqual({
      kind: "add_weight",
      weight_kg: 30,
      reps: 8,
      sets: 2,
    });
  });
});

describe("progression at the edges of the ladder", () => {
  const done = [work(12, 20, 1), work(12, 20, 2), work(12, 20, 3)];

  it("takes a step above 2.5 kg that is small for the load at 12 reps", () => {
    const heavy = [work(12, 50, 1), work(12, 50, 2)];

    expect(suggestProgression(heavy, [50, 54])).toMatchObject({
      kind: "add_weight",
      weight_kg: 54,
    });
  });

  it("keeps adding reps at the top of the ladder", () => {
    expect(suggestProgression(done, [10, 20])).toMatchObject({
      kind: "add_reps",
      weight_kg: 20,
      targets: [
        { set_number: 1, reps: 13 },
        { set_number: 2, reps: 13 },
        { set_number: 3, reps: 13 },
      ],
    });
  });
});
