import { describe, expect, it } from "vitest";
import { z } from "zod";
import { appFetch } from "./auth-flow";
import { getAt } from "./read-flow";
import { createBike, createStrength, GLOBAL_EXERCISE_ID, send, userToken } from "./training-flow";

const LiftSchema = z.strictObject({
  weight_kg: z.number(),
  reps: z.number(),
  duration_s: z.number().nullable(),
});

const OverviewSchema = z.strictObject({
  exercises: z.array(
    z.strictObject({
      exercise_id: z.string(),
      exercise_name: z.string(),
      exercise_name_de: z.string().nullable(),
      exercise_display_name: z.string(),
      muscle_group: z.string(),
      last_performed_on: z.string(),
      last_best: LiftSchema,
      first_best_in_window: LiftSchema.nullable(),
      sessions_in_window: z.number(),
      suggestion: z.object({ kind: z.string() }),
      last_e1rm_kg: z.number().nullable(),
    }),
  ),
});

const BENCH = "barbell-bench-press-medium-grip";
const PULLUPS = "pullups";

// Wednesday 2026-12-02 in Berlin: eight weeks reach back to Monday 2026-10-12.
const NOW = Date.UTC(2026, 11, 2, 12);

async function lift(
  token: string,
  performedOn: string,
  exerciseId: string,
  sets: readonly (readonly [number, number])[],
): Promise<void> {
  const body = JSON.stringify({
    type: "strength",
    performed_on: performedOn,
    exercises: [
      {
        exercise_id: exerciseId,
        sets: sets.map(([reps, weight]) => ({ reps, weight_kg: weight })),
      },
    ],
  });

  const response = await send(token, "POST", "/api/sessions", body);

  expect(response.status).toBe(201);
}

async function overview(
  token: string,
  query: string,
): Promise<z.infer<typeof OverviewSchema>["exercises"]> {
  const response = await getAt(NOW, token, "/api/stats/progression" + query);
  expect(response.status).toBe(200);

  return OverviewSchema.parse(await response.json()).exercises;
}

describe("progression overview", () => {
  it("lists each exercise of the window, newest first, with its suggestion", async () => {
    const token = await userToken("po-overview");
    await lift(token, "2026-10-05", BENCH, [[8, 100]]);
    await lift(token, "2026-10-20", BENCH, [
      [8, 60],
      [8, 60],
    ]);
    await lift(token, "2026-11-24", BENCH, [
      [12, 62.5],
      [12, 62.5],
    ]);
    await lift(token, "2026-11-26", PULLUPS, [
      [8, 0],
      [10, 0],
    ]);
    await createStrength(token, "2026-12-01");
    await createBike(token, "2026-12-02");

    const rows = await overview(token, "");
    expect(rows.map((row) => row.exercise_id)).toEqual([GLOBAL_EXERCISE_ID, PULLUPS, BENCH]);
    expect(rows.map((row) => row.suggestion.kind)).toEqual(["repeat", "add_reps", "add_weight"]);
    expect(rows.map((row) => row.last_e1rm_kg)).toEqual([84, null, 87.5]);
    expect(rows[0]).toMatchObject({
      last_performed_on: "2026-12-01",
      last_best: { weight_kg: 70, reps: 6 },
      first_best_in_window: null,
      sessions_in_window: 1,
    });
    expect(rows[2]).toMatchObject({
      exercise_name: "Barbell Bench Press - Medium Grip",
      exercise_name_de: "Bankdrücken mit Langhantel, mittlerer Griff",
      muscle_group: "chest",
      last_performed_on: "2026-11-24",
      last_best: { weight_kg: 62.5, reps: 12 },
      first_best_in_window: { weight_kg: 60, reps: 8 },
      sessions_in_window: 2,
    });
  });
});

describe("progression overview window and scope", () => {
  it("narrows the window with weeks and rejects weeks outside 1 to 52", async () => {
    const token = await userToken("po-window");
    await lift(token, "2026-11-27", BENCH, [[8, 60]]);
    await createStrength(token, "2026-11-30");

    expect((await overview(token, "?weeks=1")).map((row) => row.exercise_id)).toEqual([
      GLOBAL_EXERCISE_ID,
    ]);
    expect(await overview(token, "?weeks=2")).toHaveLength(2);

    const statuses = await Promise.all(
      ["0", "53", "x"].map(
        async (weeks) => (await getAt(NOW, token, "/api/stats/progression?weeks=" + weeks)).status,
      ),
    );

    expect(statuses).toEqual([400, 400, 400]);
  });

  it("keeps other users' sets out and answers an empty list for a new user", async () => {
    const owner = await userToken("po-owner");
    await createStrength(owner, "2026-12-01");
    const stranger = await userToken("po-stranger");

    expect(await overview(stranger, "")).toEqual([]);
    expect(await overview(owner, "")).toHaveLength(1);
    expect((await appFetch("/api/stats/progression")).status).toBe(401);
  });
});
