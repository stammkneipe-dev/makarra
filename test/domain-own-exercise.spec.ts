import { describe, expect, it } from "vitest";

import { MUSCLES } from "../src/domain/muscles";
import type { ExerciseName, MuscleChoice } from "../src/domain/own-exercise";
import {
  archivedAt,
  duplicateOf,
  groupOfMuscle,
  nameKey,
  resolveMuscles,
} from "../src/domain/own-exercise";

describe("groupOfMuscle", () => {
  it("maps all 11 muscles onto a body group", () => {
    expect(MUSCLES.map((muscle) => groupOfMuscle(muscle))).toEqual([
      "chest",
      "back",
      "shoulders",
      "arms",
      "arms",
      "arms",
      "legs",
      "legs",
      "legs",
      "legs",
      "core",
    ]);
  });
});

describe("resolveMuscles", () => {
  it("derives the group from the primary muscle", () => {
    expect(
      resolveMuscles("strength", { muscles: [{ muscle: "biceps", role: "primary" }] }),
    ).toEqual({ ok: true, muscle_group: "arms", muscles: [{ muscle: "biceps", role: "primary" }] });
  });

  it("falls back from a group alone", () => {
    expect(resolveMuscles("strength", { muscle_group: "core" })).toEqual({
      ok: true,
      muscle_group: "core",
      muscles: [{ muscle: "abs", role: "primary" }],
    });
    expect(resolveMuscles("strength", { muscle_group: "legs" })).toEqual({
      ok: true,
      muscle_group: "legs",
      muscles: [],
    });
    expect(resolveMuscles("strength", { muscle_group: "cardio" }).ok).toBe(false);
  });
});

describe("resolveMuscles refusals", () => {
  it("gives cardio no muscles", () => {
    expect(resolveMuscles("cardio", {})).toEqual({ ok: true, muscle_group: "cardio", muscles: [] });
    expect(resolveMuscles("cardio", { muscles: [{ muscle: "quads", role: "primary" }] }).ok).toBe(
      false,
    );
  });

  it("refuses broken choices", () => {
    const refused: readonly MuscleChoice[] = [
      {
        muscles: [
          { muscle: "chest", role: "primary" },
          { muscle: "back", role: "primary" },
        ],
      },
      {
        muscles: [
          { muscle: "chest", role: "primary" },
          { muscle: "chest", role: "secondary" },
        ],
      },
      { muscles: [{ muscle: "chest", role: "primary" }], muscle_group: "legs" },
      { muscles: [{ muscle: "pecs", role: "primary" }] },
      {},
    ];

    for (const choice of refused) expect(resolveMuscles("strength", choice).ok).toBe(false);
  });

  it("names the field of an unknown muscle", () => {
    expect(resolveMuscles("strength", { muscles: [{ muscle: "pecs", role: "primary" }] })).toEqual({
      ok: false,
      issue: { path: "muscles.0.muscle", message: "Unknown muscle." },
    });
  });
});

describe("nameKey", () => {
  it("folds case, umlauts, punctuation and spaces", () => {
    expect(nameKey("  Bankdrücken mit Langhantel, mittlerer Griff ")).toBe(
      nameKey("bankdruecken mit langhantel mittlerer griff"),
    );
    expect(nameKey("Straße Café")).toBe("strasse cafe");
    expect(nameKey("!!!")).toBe("");
  });
});

describe("duplicateOf", () => {
  const names: readonly ExerciseName[] = [
    { id: "own-1", user_id: "u-1", name: "Beinpresse", name_de: null },
    { id: "leg-press", user_id: null, name: "Leg Press", name_de: "Beinpresse" },
    { id: "own-2", user_id: "u-1", name: "Brustpresse Studio", name_de: null },
  ];

  it("prefers the catalog", () => {
    expect(duplicateOf("beinpresse", names)).toEqual({ reason: "catalog_name", id: "leg-press" });
  });

  it("finds own names and skips the renamed row", () => {
    expect(duplicateOf("brustpresse  studio", names)).toEqual({ reason: "own_name", id: "own-2" });
    expect(duplicateOf("Brustpresse studio", names, "own-2")).toBeUndefined();
    expect(duplicateOf("Rudern", names)).toBeUndefined();
  });
});

describe("archivedAt", () => {
  it("keeps, sets and clears", () => {
    expect(archivedAt("t1", true, "t2")).toBe("t1");
    expect(archivedAt(null, true, "t2")).toBe("t2");
    expect(archivedAt("t1", false, "t2")).toBeNull();
    expect(archivedAt("t1", undefined, "t2")).toBe("t1");
  });
});
