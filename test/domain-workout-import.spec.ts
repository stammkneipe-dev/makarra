import { describe, expect, it } from "vitest";
import { catalogIndex, matchExercise, nameSuggestions } from "../src/domain/import/catalog";
import type { CatalogEntry } from "../src/domain/import/catalog";
import { parseCsv } from "../src/domain/import/csv";
import type { CsvRow } from "../src/domain/import/csv";
import { parseWorkoutExport } from "../src/domain/import/parse";
import { planImport, summarizeImport } from "../src/domain/import/plan";
import type { ImportPlan, PlanResult } from "../src/domain/import/plan";
import type { ParsedImport } from "../src/domain/import/types";
import {
  FITNOTES_CSV,
  HEVY_CSV,
  QUOTED_CSV,
  STRONG_CSV,
  UNKNOWN_CSV,
  UNTERMINATED_CSV,
} from "./import-fixtures";

const ENTRIES: readonly CatalogEntry[] = [
  {
    id: "barbell-squat",
    userId: null,
    name: "Barbell Squat",
    nameDe: "Kniebeuge",
    kind: "strength",
    measure: "reps",
  },
  {
    id: "plank",
    userId: null,
    name: "Plank",
    nameDe: "Unterarmstütz",
    kind: "strength",
    measure: "time",
  },
  {
    id: "running",
    userId: null,
    name: "Running",
    nameDe: "Laufen",
    kind: "cardio",
    measure: "reps",
  },
  {
    id: "bent-over-barbell-row",
    userId: null,
    name: "Bent Over Barbell Row",
    nameDe: "Vorgebeugtes Langhantelrudern",
    kind: "strength",
    measure: "reps",
  },
  {
    id: "ergometer",
    userId: "user-1",
    name: "Ergometer",
    nameDe: null,
    kind: "bike",
    measure: "reps",
  },
];

const INDEX = catalogIndex(ENTRIES);

function parsed(text: string): ParsedImport {
  const result = parseWorkoutExport(text);

  if (!result.ok) throw new Error(result.message);

  return result.file;
}

function csvRows(text: string): readonly CsvRow[] {
  const result = parseCsv(text);

  if (!result.ok) throw new Error(result.message);

  return result.rows;
}

function planOf(result: PlanResult): ImportPlan {
  if (!result.ok) throw new Error("Expected a plan, got unknown: " + result.unknown.join(", "));

  return result.plan;
}

function unknownOf(result: PlanResult): readonly string[] {
  if (result.ok) throw new Error("Expected unknown names, got a plan");

  return result.unknown;
}

describe("csv", () => {
  it("keeps quoted commas, quotes, and line breaks", () => {
    const rows = csvRows(QUOTED_CSV);

    expect(rows[0]).toEqual(["title", "start_time", "exercise_title", "set_index", "reps"]);
    expect(rows[1]?.[0]).toBe("Squat, heavy");
    expect(rows[1]?.[2]).toBe('Bench "Max" Press');
    expect(csvRows('a,b\n"line\nbreak",c')[1]?.[0]).toBe("line\nbreak");
  });

  it("refuses an unterminated quote", () => {
    expect(parseCsv(UNTERMINATED_CSV)).toEqual({
      ok: false,
      message: "Ein Anführungszeichen in der Datei ist nicht geschlossen.",
    });
  });
});

describe("Hevy parser", () => {
  it("reads a Hevy export, one workout per start time", () => {
    const file = parsed(HEVY_CSV);

    expect(file.source).toBe("hevy");
    expect(file.workouts).toHaveLength(2);
    expect(file.skippedRows).toBe(1);

    const [push] = file.workouts;

    expect(push?.performedOn).toBe("2024-01-15");
    expect(push?.notes).toBe("Push Day");
    expect(push?.exercises.map((exercise) => exercise.name)).toEqual([
      "Barbell Squat",
      "Plank",
      "Unicorn Press",
    ]);
  });

  it("keeps Hevy warm-ups apart and reads cardio fields", () => {
    const [push, pull] = parsed(HEVY_CSV).workouts;

    expect(push?.exercises[0]?.warmupSets).toEqual([
      { reps: 10, weightKg: 40, durationSeconds: null, distanceM: null },
    ]);
    expect(push?.exercises[0]?.sets).toEqual([
      { reps: 5, weightKg: 80, durationSeconds: null, distanceM: null },
    ]);

    const running = pull?.exercises.find((exercise) => exercise.name === "Running");

    expect(running?.sets[0]).toEqual({
      reps: 0,
      weightKg: 0,
      durationSeconds: 1800,
      distanceM: 5000,
    });
  });
});

describe("Strong and FitNotes parsers", () => {
  it("reads a Strong export with workout notes and set order", () => {
    const file = parsed(STRONG_CSV);

    expect(file.source).toBe("strong");
    expect(file.workouts).toHaveLength(2);
    expect(file.skippedRows).toBe(0);

    const [legs] = file.workouts;

    expect(legs?.performedOn).toBe("2024-02-01");
    expect(legs?.notes).toBe("Heavy day");
    expect(legs?.exercises[0]?.sets).toHaveLength(2);
    expect(legs?.exercises[1]?.sets[0]?.durationSeconds).toBe(60);
  });

  it("reads a FitNotes export, one workout per day, kg before lbs", () => {
    const [day] = parsed(FITNOTES_CSV).workouts;
    const deadlift = day?.exercises.find((exercise) => exercise.name === "Deadlift");

    expect(parsed(FITNOTES_CSV).source).toBe("fitnotes");
    expect(parsed(FITNOTES_CSV).workouts).toHaveLength(1);
    expect(day?.performedOn).toBe("2024-03-01");
    expect(day?.exercises[0]?.sets).toHaveLength(2);
    expect(deadlift?.sets[0]?.weightKg).toBe(45.36);
    expect(day?.exercises[1]?.sets[0]?.durationSeconds).toBe(90);
  });

  it("refuses a file it does not know", () => {
    expect(parseWorkoutExport(UNKNOWN_CSV).ok).toBe(false);
  });
});

describe("catalog mapping", () => {
  it("matches exact English and German names, then the normalized key", () => {
    expect(matchExercise("Barbell Squat", INDEX)?.id).toBe("barbell-squat");
    expect(matchExercise("Kniebeuge", INDEX)?.id).toBe("barbell-squat");
    expect(matchExercise("  barbell   squat! ", INDEX)?.id).toBe("barbell-squat");
    expect(matchExercise("Unicorn Press", INDEX)).toBeUndefined();
  });

  it("suggests catalog names that share a word", () => {
    expect(nameSuggestions("Hack Squat Machine", INDEX)).toContain("Kniebeuge");
  });

  it("lists unmatched names with their set counts", () => {
    const summary = summarizeImport(parsed(HEVY_CSV), INDEX);

    expect(summary.workouts).toBe(2);
    expect(summary.unmatched).toEqual([{ name: "Unicorn Press", sets: 1, suggestions: [] }]);
  });
});

describe("import plan", () => {
  it("maps known names, converts time and cardio sets, and skips the rest", () => {
    const plan = planOf(planImport(parsed(HEVY_CSV), INDEX, []));

    expect(plan.counts.workouts).toBe(2);
    expect(plan.counts.skippedNames).toEqual(["Unicorn Press"]);
    expect(plan.counts.skippedSets).toBe(1);

    const [push, pull] = plan.workouts;

    expect(push?.entries.map((entry) => entry.exerciseId)).toEqual(["barbell-squat", "plank"]);
    expect(push?.entries[1]?.sets[0]).toMatchObject({ reps: 1, duration_s: 60 });

    const running = pull?.entries.find((entry) => entry.exerciseId === "running");

    expect(running?.sets[0]).toMatchObject({
      reps: 1,
      weight_kg: 0,
      duration_s: 1800,
      distance_m: 5000,
    });
  });

  it("uses the user's choice for an unmatched name", () => {
    const plan = planOf(planImport(parsed(HEVY_CSV), INDEX, [["Unicorn Press", "Plank"]]));
    const planks = plan.workouts[0]?.entries.filter((item) => item.exerciseId === "plank");

    // The source's own Plank plus the mapped Unicorn Press stay two entries, in file order.
    expect(planks?.length).toBe(2);
    // Plank holds time: 8 reps without seconds is the old app's 8 s hold, stored as reps 1.
    expect(planks?.[1]?.sets[0]).toMatchObject({ reps: 1, duration_s: 8 });
  });

  it("reports a chosen name the catalog does not know", () => {
    expect(
      unknownOf(planImport(parsed(HEVY_CSV), INDEX, [["Unicorn Press", "Nope Press"]])),
    ).toEqual(["Nope Press"]);
  });

  it("skips a mapping to a bike exercise", () => {
    const plan = planOf(planImport(parsed(HEVY_CSV), INDEX, [["Unicorn Press", "Ergometer"]]));

    expect(plan.counts.skippedNames).toContain("Unicorn Press");
  });
});
