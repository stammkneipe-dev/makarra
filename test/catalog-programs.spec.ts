import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

const BUILTIN_IDS = [
  "ganzkoerper-einsteiger-3",
  "kurzhantel-ganzkoerper-3",
  "oberkoerper-unterkoerper-4",
  "push-pull-beine-3",
  "push-pull-beine-6",
];

const IdRows = z.array(z.object({ id: z.string(), next_program_id: z.string().nullable() }));

describe("built-in programs migration", () => {
  it("seeds the five programs in order, each pointing at an existing next program", async () => {
    const result = await env.DB.prepare(
      "SELECT id, next_program_id FROM programs WHERE user_id IS NULL ORDER BY position",
    ).all();

    const rows = IdRows.parse(result.results);

    expect(rows.map((row) => row.id)).toEqual(BUILTIN_IDS);

    for (const row of rows) expect(BUILTIN_IDS).toContain(row.next_program_id);
  });

  it("uses only strength catalog exercises with a German name", async () => {
    const result = await env.DB.prepare(
      "SELECT pe.exercise_id, e.kind, e.user_id, e.name_de FROM program_exercises pe" +
        " JOIN exercises e ON e.id = pe.exercise_id",
    ).all();

    const rows = z
      .array(
        z.object({
          exercise_id: z.string(),
          kind: z.string(),
          user_id: z.string().nullable(),
          name_de: z.string().nullable(),
        }),
      )
      .parse(result.results);

    expect(rows).toHaveLength(72);

    for (const row of rows) expect(row).toMatchObject({ kind: "strength", user_id: null });

    for (const row of rows) expect(row.name_de).not.toBeNull();
  });

  it("leaves no dangling foreign key", async () => {
    const result = await env.DB.prepare("PRAGMA foreign_key_check").all();

    expect(result.results).toEqual([]);
  });
});
