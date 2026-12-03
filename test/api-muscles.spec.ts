import { describe, expect, it } from "vitest";
import { z } from "zod";
import { appFetch } from "./auth-flow";
import { getAt } from "./read-flow";
import { createBike, send, userToken } from "./training-flow";

const VolumeSchema = z.strictObject({
  weeks: z.array(
    z.strictObject({
      week_start: z.string(),
      week_end: z.string(),
      muscles: z.array(
        z.strictObject({
          muscle: z.string(),
          sets: z.number(),
          direct_sets: z.number(),
          tonnage_kg: z.number(),
        }),
      ),
      unassigned_sets: z.number(),
    }),
  ),
  summary: z.array(
    z.strictObject({
      muscle: z.string(),
      current_sets: z.number(),
      average_sets: z.number().nullable(),
      weeks_averaged: z.number(),
    }),
  ),
});

// Wednesday 2026-12-02 in Berlin: the current week starts Monday 2026-11-30.
const NOW = Date.UTC(2026, 11, 2, 12);

type Entry = Readonly<{ exercise_id: string; sets: readonly Readonly<Record<string, number>>[] }>;

async function session(
  token: string,
  performedOn: string,
  exercises: readonly Entry[],
): Promise<void> {
  const body = JSON.stringify({ type: "strength", performed_on: performedOn, exercises });

  expect((await send(token, "POST", "/api/sessions", body)).status).toBe(201);
}

async function volume(token: string, query: string): Promise<z.infer<typeof VolumeSchema>> {
  const response = await getAt(NOW, token, "/api/stats/muscles" + query);

  expect(response.status).toBe(200);

  return VolumeSchema.parse(await response.json());
}

async function customExercise(token: string, id: string, muscleGroup: string): Promise<void> {
  const body = JSON.stringify({ id, name: id, muscle_group: muscleGroup, kind: "strength" });

  expect((await send(token, "POST", "/api/exercises", body)).status).toBe(201);
}

const BENCH_SET = { reps: 8, weight_kg: 60 };

describe("muscle volume", () => {
  it("counts primary sets 1 and secondary sets 0.5", async () => {
    const token = await userToken("mv-weights");

    await session(token, "2026-12-01", [
      { exercise_id: "barbell-bench-press-medium-grip", sets: [BENCH_SET, BENCH_SET, BENCH_SET] },
      {
        exercise_id: "barbell-curl",
        sets: [
          { reps: 10, weight_kg: 30 },
          { reps: 10, weight_kg: 30 },
        ],
      },
    ]);

    const result = await volume(token, "");
    const current = result.weeks.at(-1);

    expect(result.weeks).toHaveLength(8);
    expect(current?.muscles).toEqual([
      { muscle: "chest", sets: 3, direct_sets: 3, tonnage_kg: 1440 },
      { muscle: "shoulders", sets: 1.5, direct_sets: 0, tonnage_kg: 0 },
      { muscle: "biceps", sets: 2, direct_sets: 2, tonnage_kg: 600 },
      { muscle: "triceps", sets: 1.5, direct_sets: 0, tonnage_kg: 0 },
    ]);
    expect(result.summary.map((entry) => entry.muscle)).toEqual([
      "chest",
      "back",
      "shoulders",
      "biceps",
      "triceps",
      "forearms",
      "quads",
      "hamstrings",
      "glutes",
      "calves",
      "abs",
    ]);
    expect(result.summary[0]).toEqual({
      muscle: "chest",
      current_sets: 3,
      average_sets: null,
      weeks_averaged: 0,
    });
  });
});

describe("muscle volume, averages from the fi", () => {
  it("averages from the first trained week and leaves out cardio, rides and other users", async () => {
    const token = await userToken("mv-average");
    const other = await userToken("mv-other");

    await session(token, "2026-11-17", [
      { exercise_id: "barbell-bench-press-medium-grip", sets: [BENCH_SET, BENCH_SET] },
    ]);
    await session(token, "2026-12-01", [
      { exercise_id: "rowing-machine", sets: [{ duration_s: 600 }] },
    ]);
    await createBike(token, "2026-12-02");
    await session(other, "2026-12-01", [
      { exercise_id: "barbell-bench-press-medium-grip", sets: [BENCH_SET] },
    ]);

    const result = await volume(token, "");

    expect(result.weeks.at(-1)?.muscles).toEqual([]);
    expect(result.summary[0]).toEqual({
      muscle: "chest",
      current_sets: 0,
      average_sets: 1,
      weeks_averaged: 2,
    });
  });
});

describe("muscle volume, counts a custom", () => {
  it("counts a custom taxonomy group and leaves free text unassigned", async () => {
    const token = await userToken("mv-custom");

    await customExercise(token, "mv-fly", "chest");
    await customExercise(token, "mv-arme", "Arme");
    await session(token, "2026-12-01", [
      { exercise_id: "mv-fly", sets: [BENCH_SET] },
      { exercise_id: "mv-arme", sets: [BENCH_SET, BENCH_SET] },
    ]);

    const current = (await volume(token, "?weeks=1")).weeks.at(-1);

    expect(current?.muscles).toEqual([
      { muscle: "chest", sets: 1, direct_sets: 1, tonnage_kg: 480 },
    ]);
    expect(current?.unassigned_sets).toBe(2);
  });
});

describe("muscle volume, 0", () => {
  it.each(["0", "53", "x"])("rejects weeks=%s", async (weeks) => {
    const token = await userToken("mv-invalid");

    expect((await getAt(NOW, token, "/api/stats/muscles?weeks=" + weeks)).status).toBe(400);
  });

  it("needs a token", async () => {
    expect((await appFetch("/api/stats/muscles")).status).toBe(401);
  });
});
