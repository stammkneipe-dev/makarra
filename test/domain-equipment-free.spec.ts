import { describe, expect, it } from "vitest";

import { exerciseNeeds, isEquipmentFree, ruleNeeds } from "../src/domain/exercise-needs";
import type { EquipmentFreeSource } from "../src/domain/exercise-needs";
import { EXERCISE_NEEDS_OVERRIDES } from "../src/domain/exercise-needs-overrides";
import { gymShows } from "../src/domain/gyms";
import type { NeedsSource } from "../src/domain/exercise-needs";

function row(
  id: string,
  name: string,
  equipment: NeedsSource["equipment"],
  kind = "strength",
): EquipmentFreeSource {
  return { id, user_id: null, name, equipment, kind };
}

describe("chin and body-up patterns", () => {
  it("matches chin-up names without catching machine, stretch or press-to-chin", () => {
    expect(ruleNeeds("Chin-Up", "bodyweight")).toMatchObject({ needs: [["pull_up_bar"]] });
    expect(ruleNeeds("Gorilla Chin/Crunch", "bodyweight")).toMatchObject({
      needs: [["pull_up_bar"]],
    });
    expect(ruleNeeds("Side To Side Chins", "other")).toMatchObject({
      needs: [["pull_up_bar"]],
    });
    expect(ruleNeeds("Chin To Chest Stretch", "bodyweight")).toMatchObject({ needs: [] });
    expect(ruleNeeds("Rowing Machine", null)).toEqual({ kind: "unmapped" });
    expect(ruleNeeds("Lying Close-Grip Barbell Triceps Press To Chin", "barbell")).toMatchObject({
      needs: [["barbell"], ["flat_bench", "adjustable_bench"]],
    });
    expect(ruleNeeds("Body-Up", "bodyweight")).toMatchObject({ needs: [] });
  });

  it("keeps actual bodyweight gear rows required and rowing-machine passing as unmapped", () => {
    const filter = { available: ["dumbbells"], allow: [], deny: [] };

    expect(gymShows(row("rowing-machine", "Rowing Machine", null, "cardio"), filter)).toBe(true);
    expect(gymShows(row("pullups", "Pullups", "bodyweight"), { ...filter, available: [] })).toBe(
      false,
    );
    expect(
      exerciseNeeds(row("pullups", "Pullups", "bodyweight"), EXERCISE_NEEDS_OVERRIDES),
    ).toEqual({ kind: "mapped", needs: [["pull_up_bar"]], confidence: "high" });
  });
});

describe("equipment_free", () => {
  it("is true for explicit no-gear bodyweight strength only", () => {
    expect(isEquipmentFree(row("pushups", "Pushups", "bodyweight"))).toBe(true);
    expect(isEquipmentFree(row("plank", "Plank", "bodyweight"))).toBe(true);
    expect(isEquipmentFree(row("body-up", "Body-Up", "bodyweight"))).toBe(true);
    expect(
      isEquipmentFree({
        id: "own",
        user_id: "u",
        name: "Mein Liegestütz",
        equipment: "bodyweight",
        kind: "strength",
      }),
    ).toBe(true);
  });

  it("fails closed for gear, null, cardio and unknown kinds", () => {
    for (const id of [
      "bench-dips",
      "pullups",
      "chin-up",
      "hanging-leg-raise",
      "hanging-pike",
      "dips-triceps-version",
      "decline-crunch",
      "bench-jump",
    ]) {
      expect(isEquipmentFree(row(id, id.replaceAll("-", " "), "bodyweight"))).toBe(false);
    }

    expect(isEquipmentFree(row("mountain-climbers", "Mountain Climbers", null))).toBe(false);
    expect(isEquipmentFree(row("rowing-machine", "Rowing Machine", null, "cardio"))).toBe(false);
    expect(isEquipmentFree(row("pushups", "Pushups", "bodyweight", "cardio"))).toBe(false);
    expect(isEquipmentFree(row("pushups", "Pushups", "bodyweight", "mobility"))).toBe(false);
  });
});
