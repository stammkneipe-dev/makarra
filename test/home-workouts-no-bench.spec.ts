import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import { send, userToken } from "./training-flow";

const DescriptionSchema = z.object({ display_description: z.string().nullable() });

const PlanResponseSchema = z.object({
  id: z.string(),
  exercises: z.array(z.object({ exercise_id: z.string() })),
});

function noBenchQueries(): readonly string[] {
  return env.TEST_MIGRATIONS.filter(
    (entry: Readonly<{ name: string }>) => entry.name === "0053_home_workouts_no_bench.sql",
  ).flatMap((entry: Readonly<{ queries: readonly string[] }>) => entry.queries);
}

describe("home workout definitions without bench dips", () => {
  it("uses close-grip triceps push-ups in the three affected definitions", async () => {
    const program = await env.DB.prepare(
      "SELECT exercise_id FROM program_exercises WHERE id = 'zuhause-ganzkoerper-3:a:4'",
    ).first("exercise_id");

    expect(program).toBe("push-ups-close-triceps-position");

    const ready = await env.DB.prepare(
      "SELECT id, exercise_id FROM ready_workout_exercises" +
        " WHERE id IN ('zuhause-oberkoerper-15:3', 'zuhause-ganzkoerper-30:4') ORDER BY id",
    ).all();

    expect(ready.results).toEqual([
      { id: "zuhause-ganzkoerper-30:4", exercise_id: "push-ups-close-triceps-position" },
      { id: "zuhause-oberkoerper-15:3", exercise_id: "push-ups-close-triceps-position" },
    ]);
  });

  it("no longer references bench-dips in home definitions", async () => {
    const count = await env.DB.prepare(
      "SELECT (SELECT count(*) FROM program_exercises WHERE exercise_id = 'bench-dips')" +
        " + (SELECT count(*) FROM ready_workout_exercises WHERE exercise_id = 'bench-dips') AS n",
    ).first("n");

    expect(count).toBe(0);
  });
});

describe("home workout descriptions", () => {
  it("updates the affected ready-workout text in German, English and Spanish", async () => {
    const token = await userToken("home-no-bench-desc");
    const path = "/api/ready-workouts/zuhause-oberkoerper-15?locale=";

    const [de, en, es] = await Promise.all([
      send(token, "GET", path + "de"),
      send(token, "GET", path + "en"),
      send(token, "GET", path + "es"),
    ]);

    expect(DescriptionSchema.parse(await de.json()).display_description).toBe(
      "Brust, Schultern und Arme mit Liegestütz-Varianten. Ganz ohne Geräte.",
    );
    expect(DescriptionSchema.parse(await en.json()).display_description).toBe(
      "Chest, shoulders and arms with push-up variations, no equipment needed.",
    );
    expect(DescriptionSchema.parse(await es.json()).display_description).toBe(
      "Pecho, hombros y brazos con variantes de flexiones. Sin material.",
    );
  });

  it("removes the bench-dips hint from the program description", async () => {
    const token = await userToken("home-no-bench-program-desc");
    const response = await send(token, "GET", "/api/programs/zuhause-ganzkoerper-3?locale=en");

    expect(DescriptionSchema.parse(await response.json()).display_description).not.toMatch(
      /bench dips/iu,
    );
  });
});

describe("existing plans with bench dips", () => {
  it("stay unchanged when the home migration replays", async () => {
    const token = await userToken("home-no-bench-plan");

    const created = await send(
      token,
      "POST",
      "/api/plans",
      JSON.stringify({
        planned_on: "2026-12-20",
        title: "Existing bench plan",
        exercises: [{ exercise_id: "bench-dips", sets: [{ reps: 10, weight_kg: 0 }] }],
      }),
    );

    expect(created.status).toBe(201);
    const plan = PlanResponseSchema.parse(await created.json());
    const queries = noBenchQueries();

    expect(queries.length).toBeGreaterThan(0);
    await env.DB.batch(queries.map((sql) => env.DB.prepare(sql)));

    const after = await send(token, "GET", "/api/plans/" + plan.id);

    expect(PlanResponseSchema.parse(await after.json()).exercises[0]?.exercise_id).toBe(
      "bench-dips",
    );
  });
});
