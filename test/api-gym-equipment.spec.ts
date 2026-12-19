import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import { failure, send, userToken } from "./training-flow";

const GymSchema = z.object({
  id: z.string(),
  equipment: z.array(z.string()),
  equipment_detail: z.array(z.string()),
  weights: z.array(z.unknown()),
  exercise_allow: z.array(z.string()),
  exercise_deny: z.array(z.string()),
});

const ListSchema = z.object({ exercises: z.array(z.object({ id: z.string() })) });

const SuggestionSchema = z.object({
  suggestion: z.object({ kind: z.string(), weight_kg: z.number().optional() }),
});

const BENCH = "barbell-bench-press-medium-grip";
const CURL = "dumbbell-bicep-curl";
const PULLDOWN = "wide-grip-lat-pulldown";

type GymBody = {
  readonly name: string;
  readonly equipment?: readonly string[];
  readonly equipment_detail?: readonly string[];
  readonly weights?: readonly {
    readonly equipment: string;
    readonly ranges: readonly {
      readonly min_kg: number;
      readonly max_kg: number;
      readonly step_kg: number;
    }[];
  }[];
};

async function gym(token: string, body: GymBody) {
  const response = await send(token, "POST", "/api/gyms", JSON.stringify(body));

  expect(response.status).toBe(201);

  return GymSchema.parse(await response.json());
}

async function listed(token: string, query: string): Promise<string[]> {
  const response = await send(token, "GET", "/api/exercises" + query);

  expect(response.status).toBe(200);

  return ListSchema.parse(await response.json()).exercises.map((entry) => entry.id);
}

describe("gym equipment detail", () => {
  it("expands an old coarse write and derives coarse from a detail write", async () => {
    const token = await userToken("gym-detail");
    const old = await gym(token, { name: "Old", equipment: ["machine", "bodyweight"] });

    expect(old.equipment).toEqual(["machine", "bodyweight"]);
    expect(old.equipment_detail).toContain("leg_press");
    expect(old.equipment_detail).toContain("smith_machine");

    const fine = await gym(token, {
      name: "Fine",
      equipment_detail: ["lat_pulldown", "flat_bench"],
    });

    expect(fine.equipment).toEqual(["cable"]);
    expect(fine.equipment_detail).toEqual(["flat_bench", "lat_pulldown"]);

    expect(
      await failure(
        token,
        "POST",
        "/api/gyms",
        JSON.stringify({ name: "X", equipment_detail: ["rope"] }),
      ),
    ).toEqual({ status: 400, code: "validation" });
  });
});

describe("gym equipment migration", () => {
  it("migrates existing gyms from the coarse column", async () => {
    const token = await userToken("gym-migrate");
    const created = await gym(token, { name: "Legacy" });

    await env.DB.prepare(
      "UPDATE gyms SET equipment = '[\"dumbbell\",\"cable\"]', equipment_detail = '[]' WHERE id = ?1",
    )
      .bind(created.id)
      .run();

    const queries = env.TEST_MIGRATIONS.filter(
      (entry: Readonly<{ name: string }>) => entry.name === "0044_gym_equipment_detail.sql",
    )
      .flatMap((entry: Readonly<{ queries: readonly string[] }>) => entry.queries)
      .filter((sql: string) => !sql.includes("ALTER TABLE"));

    expect(queries.length).toBeGreaterThan(0);
    await env.DB.batch(queries.map((sql: string) => env.DB.prepare(sql)));

    const after = GymSchema.parse(
      await (await send(token, "GET", `/api/gyms/${created.id}`)).json(),
    );

    expect(after.equipment_detail).toEqual([
      "dumbbells",
      "adjustable_bench",
      "flat_bench",
      "lat_pulldown",
      "cable",
      "cable_crossover",
      "cable_row",
    ]);
  });
});

describe("gym exercise filter", () => {
  it("filters lists with gym=active, keeps own, honours allow and deny", async () => {
    const token = await userToken("gym-filter");

    const own = await send(
      token,
      "POST",
      "/api/exercises",
      JSON.stringify({
        kind: "strength",
        name: "Eigene Langhantel",
        equipment: "barbell",
        muscles: [{ muscle: "chest", role: "primary" }],
      }),
    );

    const ownId = z.object({ id: z.string() }).parse(await own.json()).id;
    const home = await gym(token, { name: "Home", equipment_detail: ["dumbbells", "flat_bench"] });

    const all = await listed(token, "");
    const active = await listed(token, "?gym=active&fields=summary");

    expect(all).toContain(BENCH);
    expect(active).not.toContain(BENCH);
    expect(active).not.toContain(PULLDOWN);
    expect(active).toContain(CURL);
    expect(active).toContain(ownId);

    const patched = await send(
      token,
      "PATCH",
      `/api/gyms/${home.id}`,
      JSON.stringify({ exercise_allow: [BENCH], exercise_deny: [CURL] }),
    );

    expect(patched.status).toBe(200);

    const ruled = await listed(token, "?gym=active");

    expect(ruled).toContain(BENCH);
    expect(ruled).not.toContain(CURL);
  });
});

describe("gym exercise rules", () => {
  it("refuses an exercise in both lists", async () => {
    const token = await userToken("gym-rules-clash");
    const home = await gym(token, { name: "Home" });
    const body = JSON.stringify({ exercise_allow: [BENCH], exercise_deny: [BENCH] });

    expect(await failure(token, "PATCH", `/api/gyms/${home.id}`, body)).toEqual({
      status: 400,
      code: "validation",
    });
  });
});

describe("gym weights in progression", () => {
  it("rounds add_weight to the active gym's dumbbells", async () => {
    const token = await userToken("gym-weights");

    await gym(token, {
      name: "Home",
      equipment_detail: ["dumbbells"],
      weights: [
        {
          equipment: "dumbbells",
          ranges: [
            { min_kg: 2, max_kg: 10, step_kg: 2 },
            { min_kg: 10, max_kg: 20, step_kg: 5 },
          ],
        },
      ],
    });

    const session = {
      type: "strength",
      performed_on: "2026-12-01",
      exercises: [
        {
          exercise_id: CURL,
          sets: [
            { reps: 12, weight_kg: 9 },
            { reps: 12, weight_kg: 9 },
          ],
        },
      ],
    };

    expect((await send(token, "POST", "/api/sessions", JSON.stringify(session))).status).toBe(201);

    const response = await send(token, "GET", `/api/exercises/${CURL}/progression`);
    const body = SuggestionSchema.parse(await response.json());

    // 9 kg is off the ladder; the heaviest load at most 2.5 kg above is 10 kg.
    expect(body.suggestion).toMatchObject({ kind: "add_weight", weight_kg: 10 });
  });
});

describe("gym ready workouts", () => {
  it("drops workouts the active gym cannot do or denies an exercise of", async () => {
    const token = await userToken("gym-ready");

    const read = async (): Promise<string[]> => {
      const response = await send(token, "GET", "/api/ready-workouts?gym=active");

      expect(response.status).toBe(200);

      return z
        .object({ ready_workouts: z.array(z.object({ id: z.string() })) })
        .parse(await response.json())
        .ready_workouts.map((entry) => entry.id);
    };

    const home = await gym(token, { name: "Home", equipment_detail: ["flat_bench"] });

    expect(await read()).toContain("zuhause-ganzkoerper-15");
    expect(await read()).not.toContain("zuhause-band-15");

    await send(
      token,
      "PATCH",
      `/api/gyms/${home.id}`,
      JSON.stringify({ exercise_deny: ["plank"] }),
    );

    expect(await read()).not.toContain("zuhause-ganzkoerper-15");
  });
});
