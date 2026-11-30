import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

const CountSchema = z.object({ n: z.number() });

async function count(sql: string): Promise<number> {
  return CountSchema.parse(await env.DB.prepare(sql).first()).n;
}

describe("exercise catalog", () => {
  it("seeds the pinned catalog as global rows", async () => {
    expect(await count("SELECT count(*) AS n FROM exercises WHERE user_id IS NULL")).toBe(740);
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

  it("changes no row when the catalog migration runs again", async () => {
    const before = await env.DB.prepare("SELECT * FROM exercises ORDER BY id").all();

    const queries = env.TEST_MIGRATIONS.filter(
      (entry: Readonly<{ name: string }>) => entry.name === "0002_catalog.sql",
    ).flatMap((entry: Readonly<{ queries: readonly string[] }>) => entry.queries);

    expect(queries.length).toBeGreaterThan(0);

    await env.DB.batch(queries.map((sql: string) => env.DB.prepare(sql)));

    const after = await env.DB.prepare("SELECT * FROM exercises ORDER BY id").all();

    expect(after.results).toEqual(before.results);
  });
});
