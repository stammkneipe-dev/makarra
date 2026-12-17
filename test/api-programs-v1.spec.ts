import { describe, expect, it } from "vitest";
import { z } from "zod";

import { appFetch } from "./auth-flow";
import { ProgramListSchema } from "./program-flow";
import { userToken } from "./training-flow";

/** Per program: sessions, weeks, titles of its workouts, and its exercise entries per workout. */
const Summary = z.object({
  sessions_per_week: z.number(),
  weeks: z.number(),
  description: z.string().nullable(),
  display_title: z.string(),
  display_description: z.string().nullable(),
  workouts: z.array(z.string()),
  display_workouts: z.array(z.string()),
  entries: z.array(z.number()),
});

type Summaries = ReadonlyMap<string, z.infer<typeof Summary>>;

async function programsAs(token: string, language: string): Promise<Summaries> {
  const headers = new Headers({ Authorization: "Bearer " + token, "Accept-Language": language });
  const response = await appFetch("/api/programs", { headers });

  expect(response.status).toBe(200);
  expect(response.headers.get("Vary")).toContain("Accept-Language");

  const byId = new Map<string, z.infer<typeof Summary>>();

  for (const program of ProgramListSchema.parse(await response.json()).programs) {
    const workouts: string[] = [];
    const displayWorkouts: string[] = [];
    const entries: number[] = [];

    for (const workout of program.workouts) {
      workouts.push(workout.title);
      displayWorkouts.push(workout.display_title);
      entries.push(workout.exercises.length);
    }

    const summary = { ...program, workouts, display_workouts: displayWorkouts, entries };

    byId.set(program.id, Summary.parse(summary));
  }

  return byId;
}

const SEEDED = [
  ["push-pull-curated-by-friends-5", 5, 8, [7, 7, 8, 7, 7]],
  ["iron-basics-5x5-3", 3, 12, [3, 3]],
  ["barbell-foundations-3", 3, 12, [3, 3]],
  ["three-tiers-4", 4, 12, [3, 3, 3, 3]],
  ["power-and-pump-4", 4, 8, [6, 5, 7, 6]],
  ["golden-era-split-6", 6, 8, [6, 7, 6]],
  ["baddie-split-3", 3, 8, [4, 5, 5]],
] as const;

describe("release 1 program contents", () => {
  it.each(SEEDED)(
    "lists %s with its workouts and entries",
    async (id, sessions, weeks, entries) => {
      const programs = await programsAs(await userToken("pg-v1-" + id), "de");

      expect(programs.get(id)).toMatchObject({ sessions_per_week: sessions, weeks, entries });
    },
  );
});

const BRAND_NAMES = [
  ["power-and-pump-4", "Power & Pump 4×"],
  ["barbell-foundations-3", "Barbell Foundations 3×"],
  ["three-tiers-4", "Three Tiers 4×"],
  ["golden-era-split-6", "Golden Era Split 6×"],
  ["iron-basics-5x5-3", "Iron Basics 5×5"],
] as const;

describe("release 1 program languages", () => {
  it("keeps German in title and adds display texts in en and es", async () => {
    const token = await userToken("pg-v1-locale");
    const german = await programsAs(token, "de");
    const english = await programsAs(token, "en-US");
    const spanish = await programsAs(token, "es-MX,es;q=0.9");

    expect(german.get("power-and-pump-4")).toMatchObject({
      display_title: "Power & Pump 4×",
      display_workouts: [
        "Oberkörper Kraft",
        "Unterkörper Kraft",
        "Oberkörper Volumen",
        "Unterkörper Volumen",
      ],
    });
    expect(english.get("power-and-pump-4")).toMatchObject({
      workouts: [
        "Oberkörper Kraft",
        "Unterkörper Kraft",
        "Oberkörper Volumen",
        "Unterkörper Volumen",
      ],
      display_workouts: [
        "Upper Body Strength",
        "Lower Body Strength",
        "Upper Body Volume",
        "Lower Body Volume",
      ],
    });

    // The new programs keep their English brand name in every language (migration 0025), with the frequency (0040).
    for (const [id, title] of BRAND_NAMES) expect(spanish.get(id)?.display_title).toBe(title);
    expect(german.get("iron-basics-5x5-3")?.display_title).toBe("Iron Basics 5×5");
  });

  it("translates the older programs and keeps the friends' name", async () => {
    const token = await userToken("pg-v1-older");
    const english = await programsAs(token, "en");
    const spanish = await programsAs(token, "es");

    expect(english.get("ganzkoerper-einsteiger-3")?.display_title).toBe("Full Body Beginner 3×");
    expect(spanish.get("push-pull-curated-by-friends-5")?.display_title).toBe(
      "Push Pull Curated by Friends 5×",
    );
    expect(spanish.get("baddie-split-3")?.description).toMatch(/^Schwerpunkt Po/u);
    expect(spanish.get("baddie-split-3")?.display_description).toMatch(/^Enfoque en glúteos/u);
  });
});
