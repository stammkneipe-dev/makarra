import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import { fallbackMuscle } from "../src/domain/muscles";
import { createOwn, statusOf } from "./own-exercise-flow";
import { getAt } from "./read-flow";
import { userToken } from "./training-flow";

const BACKFILL = "0015_custom_exercises.sql";

const ROWS = [
  ["mig-core", "core", "strength"],
  ["mig-arms", "arms", "strength"],
  ["mig-free", "Brust", "strength"],
  ["mig-cardio", "cardio", "cardio"],
] as const;

describe("custom exercises migration", () => {
  it("backfills own strength rows like fallbackMuscle", async () => {
    const userId = "mig-user";
    await env.DB.prepare(
      "INSERT OR IGNORE INTO users (id, email, created_at) VALUES (?1, 'mig@example.com', '2026-01-01')",
    )
      .bind(userId)
      .run();
    await env.DB.batch(
      ROWS.map(([id, group, kind]) =>
        env.DB.prepare(
          "INSERT INTO exercises (id, user_id, name, muscle_group, kind, created_at)" +
            " VALUES (?1, ?2, ?1, ?3, ?4, '2026-01-01')",
        ).bind(id, userId, group, kind),
      ),
    );

    const backfill = env.TEST_MIGRATIONS.filter(
      (entry: Readonly<{ name: string }>) => entry.name === BACKFILL,
    )
      .flatMap((entry: Readonly<{ queries: readonly string[] }>) => entry.queries)
      .filter((sql: string) => sql.includes("UPDATE exercises SET muscles"));

    expect(backfill).toHaveLength(1);
    await env.DB.batch(backfill.map((sql: string) => env.DB.prepare(sql)));

    const rows = z
      .array(z.object({ id: z.string(), muscles: z.string() }))
      .parse(
        (
          await env.DB.prepare("SELECT id, muscles FROM exercises WHERE user_id = ?1 ORDER BY id")
            .bind(userId)
            .all()
        ).results,
      );

    const byId = new Map(rows.map((row) => [row.id, JSON.parse(row.muscles)]));

    expect(byId.get("mig-core")).toEqual([{ muscle: fallbackMuscle("core"), role: "primary" }]);
    expect(byId.get("mig-arms")).toEqual([]);
    expect(byId.get("mig-free")).toEqual([]);
    expect(byId.get("mig-cardio")).toEqual([]);
  });
});

const VolumeSchema = z.object({
  weeks: z.array(
    z.object({
      muscles: z.array(z.object({ muscle: z.string(), sets: z.number() })),
      unassigned_sets: z.number(),
    }),
  ),
});

describe("own exercise muscle volume", () => {
  it("counts an own biceps exercise under biceps", async () => {
    const token = await userToken("own-volume");

    const own = await createOwn(token, {
      name: "Kabelcurl Studio",
      kind: "strength",
      muscles: [{ muscle: "biceps", role: "primary" }],
    });

    const set = { reps: 10, weight_kg: 20 };
    const entry = { exercise_id: own.id, sets: [set, set, set] };
    const session = { type: "strength", performed_on: "2026-12-01", exercises: [entry] };

    expect(await statusOf(token, ["POST", "/api/sessions", session])).toBe(201);

    const response = await getAt(Date.UTC(2026, 11, 2, 12), token, "/api/stats/muscles?weeks=1");
    const week = VolumeSchema.parse(await response.json()).weeks.at(-1);

    expect(week?.muscles).toEqual([{ muscle: "biceps", sets: 3 }]);
    expect(week?.unassigned_sets).toBe(0);
  });
});
