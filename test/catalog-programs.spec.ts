import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

const BUILTIN_IDS = [
  "ganzkoerper-einsteiger-2",
  "ganzkoerper-einsteiger-1",
  "kurzhantel-ganzkoerper-2",
  "kurzhantel-ganzkoerper-1",
  "ganzkoerper-einsteiger-3",
  "kurzhantel-ganzkoerper-3",
  "oberkoerper-unterkoerper-4",
  "push-pull-beine-3",
  "push-pull-beine-6",
  "push-pull-curated-by-friends-5",
  "iron-basics-5x5-3",
  "barbell-foundations-3",
  "three-tiers-4",
  "power-and-pump-4",
  "golden-era-split-6",
  "baddie-split-3",
  "zuhause-ganzkoerper-1",
  "zuhause-ganzkoerper-2",
  "zuhause-ganzkoerper-3",
  "zuhause-band-2",
  "zuhause-band-3",
  "kettlebell-ganzkoerper-2",
];

const IdRows = z.array(z.object({ id: z.string(), next_program_id: z.string().nullable() }));

describe("built-in programs migration", () => {
  it("seeds the twenty-two programs in order, each pointing at an existing next program", async () => {
    const result = await env.DB.prepare(
      "SELECT id, next_program_id FROM programs WHERE user_id IS NULL ORDER BY position",
    ).all();

    const rows = IdRows.parse(result.results);

    expect(rows.map((row) => row.id)).toEqual(BUILTIN_IDS);

    for (const row of rows) expect(BUILTIN_IDS).toContain(row.next_program_id);
  });

  it("uses only catalog exercises with a German name, cardio only on the bike", async () => {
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

    expect(rows).toHaveLength(280);

    const cardio = rows.filter((row) => row.kind !== "strength").map((row) => row.exercise_id);

    expect(cardio).toEqual(["stationary-bike"]);

    for (const row of rows) expect(row.user_id).toBeNull();

    for (const row of rows) expect(row.name_de).not.toBeNull();
  });

  it("leaves no dangling foreign key", async () => {
    const result = await env.DB.prepare("PRAGMA foreign_key_check").all();

    expect(result.results).toEqual([]);
  });
});

const IRON_BASICS = "Iron Basics 5×5";

function partition<T extends { title: string }>(rows: readonly T[], title: string): [T[], T[]] {
  return [rows.filter((row) => row.title === title), rows.filter((row) => row.title !== title)];
}

describe("built-in program titles", () => {
  it("ends every built-in title in every locale with its weekly frequency, all distinct", async () => {
    const result = await env.DB.prepare(
      "SELECT p.sessions_per_week, 'de' AS locale, p.title FROM programs p WHERE p.user_id IS NULL" +
        " UNION ALL SELECT p.sessions_per_week, t.locale, t.title FROM program_translations t" +
        " JOIN programs p ON p.id = t.program_id WHERE p.user_id IS NULL AND t.locale IN ('en', 'es')",
    ).all();

    const rows = z
      .array(z.object({ sessions_per_week: z.number(), locale: z.string(), title: z.string() }))
      .parse(result.results);

    expect(rows).toHaveLength(BUILTIN_IDS.length * 3);

    // "Iron Basics 5×5" already names its scheme; a frequency suffix reads as "5×5 3×" (migration 0041).
    const [ironBasics, withFrequency] = partition(rows, IRON_BASICS);

    expect(ironBasics.map(({ title }) => title)).toStrictEqual([
      IRON_BASICS,
      IRON_BASICS,
      IRON_BASICS,
    ]);

    for (const row of withFrequency)
      expect(row.title).toMatch(new RegExp(` ${row.sessions_per_week}×$`, "u"));

    for (const locale of ["de", "en", "es"]) {
      const titles = rows.filter((row) => row.locale === locale).map((row) => row.title);

      expect(new Set(titles).size).toBe(titles.length);
    }

    const de = rows.filter((row) => row.locale === "de").map((row) => row.title);

    expect(de).toContain("Ganzkörper Einsteiger 3×");
    expect(de).toContain("Ganzkörper Einsteiger 2×");
  });
});
