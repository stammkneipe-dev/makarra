import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import { groupOfMuscle } from "../src/domain/own-exercise";
import { musclesFromColumn } from "../src/muscle-schemas";

const CountSchema = z.object({ n: z.number() });

async function count(sql: string): Promise<number> {
  return CountSchema.parse(await env.DB.prepare(sql).first()).n;
}

/** 0043 corrects these from upstream fixes; re-running an older seed restores the old text. */
const UNCORRECTED =
  "SELECT * FROM exercises WHERE id NOT IN ('wind-sprints', 'snatch-pull'," +
  " 'one-arm-kettlebell-swings', 'crunch-legs-on-exercise-ball') ORDER BY id";

describe("exercise catalog", () => {
  it("seeds the pinned catalog as global rows", async () => {
    expect(await count("SELECT count(*) AS n FROM exercises WHERE user_id IS NULL")).toBe(883);
    expect(
      await count("SELECT count(*) AS n FROM exercises WHERE id = 'ergometer' AND kind = 'bike'"),
    ).toBe(1);
    expect(await count("SELECT count(*) AS n FROM exercises WHERE muscle_group = 'legs'")).toBe(
      284,
    );
    expect(await count("SELECT count(*) AS n FROM exercises WHERE video_url IS NOT NULL")).toBe(
      873,
    );
  });

  it.each([
    "0002_catalog.sql",
    "0005_catalog_details.sql",
    "0008_cardio_catalog.sql",
    "0013_catalog_muscles.sql",
  ])("changes no row when %s runs again", async (migration) => {
    const before = await env.DB.prepare(UNCORRECTED).all();

    const queries = env.TEST_MIGRATIONS.filter(
      (entry: Readonly<{ name: string }>) => entry.name === migration,
    ).flatMap((entry: Readonly<{ queries: readonly string[] }>) => entry.queries);

    expect(queries.length).toBeGreaterThan(0);

    await env.DB.batch(queries.map((sql: string) => env.DB.prepare(sql)));

    const after = await env.DB.prepare(UNCORRECTED).all();

    expect(after.results).toEqual(before.results);
  });
});

describe("exercise details", () => {
  it("carries German names, steps in both languages, and image counts", async () => {
    expect(await count("SELECT count(*) AS n FROM exercises WHERE name_de IS NULL")).toBe(0);
    expect(
      await count(
        "SELECT count(*) AS n FROM exercises WHERE json_array_length(instructions) > 0" +
          " AND json_array_length(instructions) = json_array_length(instructions_de)" +
          // 0043 adds the swing's steps; the re-run test above restores 0005's empty list.
          " AND id <> 'one-arm-kettlebell-swings'",
      ),
    ).toBe(740);
    expect(await count("SELECT count(*) AS n FROM exercises WHERE image_count = 2")).toBe(873);
    expect(
      await count("SELECT count(*) AS n FROM exercises WHERE instructions_de LIKE '%Zoll%'"),
    ).toBe(0);

    const squat = await env.DB.prepare(
      "SELECT name_de FROM exercises WHERE id = 'barbell-squat'",
    ).first("name_de");

    expect(squat).toBe("Kniebeuge mit Langhantel");
  });
});

describe("exercise muscles", () => {
  it("gives every catalog strength row exactly one primary muscle", async () => {
    expect(
      await count(
        "SELECT count(*) AS n FROM exercises WHERE user_id IS NULL AND kind = 'strength'" +
          " AND json_array_length(muscles) > 0" +
          " AND (SELECT count(*) FROM json_each(muscles) WHERE json_extract(value, '$.role') = 'primary') = 1",
      ),
    ).toBe(741);
    expect(
      await count(
        "SELECT count(*) AS n FROM exercises WHERE kind != 'strength' AND muscles != '[]'",
      ),
    ).toBe(0);
  });

  it("uses only taxonomy ids", async () => {
    expect(
      await count(
        "SELECT count(*) AS n FROM exercises, json_each(exercises.muscles)" +
          " WHERE json_extract(value, '$.muscle') NOT IN" +
          " ('chest','back','shoulders','biceps','triceps','forearms','quads','hamstrings','glutes','calves','abs')",
      ),
    ).toBe(0);
  });

  it("corrects bench-press-powerlifting to chest", async () => {
    const muscles = await env.DB.prepare(
      "SELECT muscles FROM exercises WHERE id = 'bench-press-powerlifting'",
    ).first("muscles");

    expect(muscles).toContain('{"muscle":"chest","role":"primary"}');
  });
});

function primaryMatchesGroup(row: Readonly<{ muscle_group: string; muscles: string }>): boolean {
  return musclesFromColumn(row.muscles).some(
    (entry) => entry.role === "primary" && groupOfMuscle(entry.muscle) === row.muscle_group,
  );
}

describe("muscle groups of the catalog", () => {
  it("match the group of the primary muscle except for the bench press overrides", async () => {
    const rows = z
      .array(z.object({ id: z.string(), muscle_group: z.string(), muscles: z.string() }))
      .parse(
        (
          await env.DB.prepare(
            // Stretches (0043) have no muscles, so they never count as hard sets.
            "SELECT id, muscle_group, muscles FROM exercises WHERE user_id IS NULL AND kind = 'strength'" +
              " AND muscles != '[]'",
          ).all()
        ).results,
      );

    const mismatched = rows.filter((row) => !primaryMatchesGroup(row));

    expect(rows.length - mismatched.length).toBe(739);
    expect(mismatched.map((row) => row.id).toSorted()).toEqual([
      "bench-press-powerlifting",
      "bench-press-with-chains",
    ]);
  });
});
