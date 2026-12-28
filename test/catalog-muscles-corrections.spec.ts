import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import curated from "../data/exercise-muscles.corrections.json";

import { createOwn } from "./own-exercise-flow";
import { getAt } from "./read-flow";
import { send, userToken } from "./training-flow";

const CountSchema = z.object({ n: z.number() });

const RowSchema = z.object({
  id: z.string(),
  kind: z.string(),
  muscle_group: z.string(),
  muscles: z.string(),
});

const ExerciseMuscleRowsSchema = z.array(z.object({ id: z.string(), muscles: z.string() }));

const VolumeSchema = z.object({
  weeks: z.array(
    z.object({
      muscles: z.array(
        z.object({
          muscle: z.string(),
          sets: z.number(),
          direct_sets: z.number(),
          tonnage_kg: z.number(),
        }),
      ),
      unassigned_sets: z.number(),
    }),
  ),
});

const NOW = Date.UTC(2026, 11, 2, 12);

async function count(sql: string): Promise<number> {
  return CountSchema.parse(await env.DB.prepare(sql).first()).n;
}

async function row(id: string): Promise<z.infer<typeof RowSchema>> {
  return RowSchema.parse(
    await env.DB.prepare(
      "SELECT id, kind, muscle_group, muscles FROM exercises WHERE id = ?1 AND user_id IS NULL",
    )
      .bind(id)
      .first(),
  );
}

async function exercisesWhere(where: string): Promise<z.infer<typeof ExerciseMuscleRowsSchema>> {
  const result = await env.DB.prepare(
    "SELECT id, muscles FROM exercises WHERE " + where + " ORDER BY id",
  ).all();

  return ExerciseMuscleRowsSchema.parse(result.results);
}

function correctionQueries(): readonly string[] {
  return env.TEST_MIGRATIONS.filter(
    (entry: Readonly<{ name: string }>) => entry.name === "0052_catalog_muscles_corrections.sql",
  ).flatMap((entry: Readonly<{ queries: readonly string[] }>) => entry.queries);
}

const MUSCLE_UPDATE = /UPDATE exercises SET muscles = '(\[.*\])' WHERE id = '([^']+)'/u;

type MuscleCorrection = { readonly id: string; readonly muscles: string };

/** The curated ids live in 0052, generated from data/exercise-muscles.corrections.json. */
function correctionsFromSql(): readonly MuscleCorrection[] {
  const parsed: MuscleCorrection[] = [];

  for (const sql of correctionQueries()) {
    const match = MUSCLE_UPDATE.exec(sql);

    if (match?.[1] === undefined || match[2] === undefined)
      throw new Error("0052 query is not a curated muscle UPDATE: " + sql);

    parsed.push({ muscles: match[1], id: match[2] });
  }

  return parsed;
}

describe("catalog muscle corrections (0052) counts", () => {
  it("fills only the safe fallback-able stretch primaries", async () => {
    expect(
      await count(
        "SELECT count(*) AS n FROM exercises WHERE user_id IS NULL AND kind = 'strength'" +
          " AND json_array_length(muscles) > 0",
      ),
    ).toBe(787);
    expect(
      await count("SELECT count(*) AS n FROM exercises WHERE user_id IS NULL AND muscles = '[]'"),
    ).toBe(96);
    expect(
      await count(
        "SELECT count(*) AS n FROM exercises WHERE kind != 'strength' AND muscles != '[]'",
      ),
    ).toBe(0);
  });

  it("keeps cardio, bike, arm/leg stretches and contradictions empty", async () => {
    expect(await row("childs-pose")).toMatchObject({
      muscles: '[{"muscle":"back","role":"primary"}]',
    });
    expect(await row("seated-overhead-stretch")).toMatchObject({
      muscles: '[{"muscle":"abs","role":"primary"}]',
    });
    expect(await row("arm-circles")).toMatchObject({
      muscles: '[{"muscle":"shoulders","role":"primary"}]',
    });
    expect(await row("lower-back-curl")).toMatchObject({ muscles: "[]" });
    expect(await row("side-wrist-pull")).toMatchObject({ muscles: "[]" });
    expect(await row("90-90-hamstring")).toMatchObject({ muscles: "[]" });
    expect(await row("rowing-machine")).toMatchObject({ kind: "cardio", muscles: "[]" });
  });
});

describe("catalog muscle corrections (0052) rows", () => {
  it("applies every curated 0052 correction", async () => {
    const corrections = correctionsFromSql();
    const expected: MuscleCorrection[] = [];

    for (const { id, new_muscles } of curated.corrections)
      expected.push({ id, muscles: JSON.stringify(new_muscles) });
    expect(corrections).toEqual(expected);

    expect(corrections).toHaveLength(46);

    const applied = await Promise.all(
      corrections.map(async (correction: MuscleCorrection) => ({
        id: correction.id,
        muscles: (await row(correction.id)).muscles,
      })),
    );

    expect(applied).toEqual(
      corrections.map((correction: MuscleCorrection) => ({
        id: correction.id,
        muscles: correction.muscles,
      })),
    );
  });
});

describe("catalog muscle corrections (0052) replay", () => {
  it("re-running 0052 changes neither catalog rows nor personal exercises", async () => {
    const token = await userToken("css-own");

    const own = await createOwn(token, {
      id: "own-arm-circles",
      name: "Eigene Schulterkreise",
      kind: "strength",
      muscles: [{ muscle: "shoulders", role: "primary" }],
    });

    expect(own.muscles).toEqual([{ muscle: "shoulders", role: "primary" }]);

    const beforeCatalog = await exercisesWhere("user_id IS NULL");
    const beforeOwn = await exercisesWhere("user_id IS NOT NULL");

    const queries = correctionQueries();

    expect(queries.length).toBe(46);

    await env.DB.batch(queries.map((sql: string) => env.DB.prepare(sql)));

    expect(await exercisesWhere("user_id IS NULL")).toEqual(beforeCatalog);
    expect(await exercisesWhere("user_id IS NOT NULL")).toEqual(beforeOwn);
  });
});

describe("catalog muscle corrections (0052) metrics", () => {
  it("keeps stretch and cardio volume identical to their fallback", async () => {
    const token = await userToken("css-volume");

    const body = JSON.stringify({
      type: "strength",
      performed_on: "2026-12-01",
      exercises: [
        { exercise_id: "childs-pose", sets: [{ duration_s: 30 }] },
        { exercise_id: "arm-circles", sets: [{ reps: 10, weight_kg: 0 }] },
        { exercise_id: "90-90-hamstring", sets: [{ reps: 10, weight_kg: 0 }] },
        { exercise_id: "rowing-machine", sets: [{ duration_s: 300 }] },
      ],
    });

    expect((await send(token, "POST", "/api/sessions", body)).status).toBe(201);

    const response = await getAt(NOW, token, "/api/stats/muscles?weeks=1");

    expect(response.status).toBe(200);

    const current = VolumeSchema.parse(await response.json()).weeks.at(-1);

    expect(current?.muscles).toEqual([
      { muscle: "back", sets: 1, direct_sets: 1, tonnage_kg: 0 },
      { muscle: "shoulders", sets: 1, direct_sets: 1, tonnage_kg: 0 },
    ]);
    expect(current?.unassigned_sets).toBe(1);
  });
});
