import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

const CountSchema = z.object({ n: z.number() });

async function count(sql: string): Promise<number> {
  return CountSchema.parse(await env.DB.prepare(sql).first()).n;
}

describe("exercise catalog", () => {
  it("seeds the pinned catalog as global rows", async () => {
    expect(await count("SELECT count(*) AS n FROM exercises WHERE user_id IS NULL")).toBe(746);
    expect(
      await count("SELECT count(*) AS n FROM exercises WHERE id = 'ergometer' AND kind = 'bike'"),
    ).toBe(1);
    expect(await count("SELECT count(*) AS n FROM exercises WHERE muscle_group = 'legs'")).toBe(
      217,
    );
    expect(await count("SELECT count(*) AS n FROM exercises WHERE video_url IS NOT NULL")).toBe(
      736,
    );
  });

  it.each(["0002_catalog.sql", "0005_catalog_details.sql", "0008_cardio_catalog.sql"])(
    "changes no row when %s runs again",
    async (migration) => {
      const before = await env.DB.prepare("SELECT * FROM exercises ORDER BY id").all();

      const queries = env.TEST_MIGRATIONS.filter(
        (entry: Readonly<{ name: string }>) => entry.name === migration,
      ).flatMap((entry: Readonly<{ queries: readonly string[] }>) => entry.queries);

      expect(queries.length).toBeGreaterThan(0);

      await env.DB.batch(queries.map((sql: string) => env.DB.prepare(sql)));

      const after = await env.DB.prepare("SELECT * FROM exercises ORDER BY id").all();

      expect(after.results).toEqual(before.results);
    },
  );
});

describe("exercise details", () => {
  it("carries German names, steps in both languages, and image counts", async () => {
    expect(await count("SELECT count(*) AS n FROM exercises WHERE name_de IS NULL")).toBe(0);
    expect(
      await count(
        "SELECT count(*) AS n FROM exercises WHERE json_array_length(instructions) > 0" +
          " AND json_array_length(instructions) = json_array_length(instructions_de)",
      ),
    ).toBe(740);
    expect(await count("SELECT count(*) AS n FROM exercises WHERE image_count = 2")).toBe(736);
    expect(
      await count("SELECT count(*) AS n FROM exercises WHERE instructions_de LIKE '%Zoll%'"),
    ).toBe(0);

    const squat = await env.DB.prepare(
      "SELECT name_de FROM exercises WHERE id = 'barbell-squat'",
    ).first("name_de");

    expect(squat).toBe("Kniebeuge mit Langhantel");
  });
});
