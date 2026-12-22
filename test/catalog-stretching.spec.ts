import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import { send, userToken } from "./training-flow";

const RowSchema = z.object({
  id: z.string(),
  name: z.string(),
  name_de: z.string().nullable(),
  kind: z.string(),
  measure: z.string(),
  equipment: z.string().nullable(),
  muscles: z.string(),
  image_count: z.number(),
});

async function row(id: string): Promise<z.infer<typeof RowSchema>> {
  return RowSchema.parse(
    await env.DB.prepare(
      "SELECT id, name, name_de, kind, measure, equipment, muscles, image_count FROM exercises" +
        " WHERE id = ?1",
    )
      .bind(id)
      .first(),
  );
}

describe("stretching and cardio catalog (0043)", () => {
  it("adds every skipped free-exercise-db row with a German name and two images", async () => {
    const added = await env.DB.prepare(
      "SELECT kind, count(*) AS n FROM exercises WHERE user_id IS NULL" +
        " AND created_at = '2026-12-19T00:00:00.000Z' AND name_de IS NOT NULL AND image_count = 2" +
        " GROUP BY kind ORDER BY kind",
    ).all();

    expect(added.results).toEqual([
      { kind: "cardio", n: 14 },
      { kind: "strength", n: 123 },
    ]);
  });

  it("logs a held stretch as a time set without adding strength volume", async () => {
    expect(await row("childs-pose")).toMatchObject({
      name_de: "Kindhaltung",
      kind: "strength",
      measure: "time",
      equipment: "bodyweight",
      // 0052 stores the same primary the server already derived from muscle_group=back.
      muscles: '[{"muscle":"back","role":"primary"}]',
    });
    expect(await row("arm-circles")).toMatchObject({ measure: "reps", equipment: "bodyweight" });
    expect(await row("adductor-groin")).toMatchObject({ equipment: null });
  });
});

describe("upstream corrections (0043)", () => {
  it("applies the clearly right free-exercise-db fixes", async () => {
    expect(await row("split-squats")).toMatchObject({
      name: "Alternating Split Squat Jumps",
      measure: "reps",
    });
    expect((await row("frog-hops")).muscles).toContain("primary");
    expect(await row("dancers-stretch")).toMatchObject({ name: "Seated Spinal Twist" });
    expect(await row("crossover-reverse-lunge")).toMatchObject({
      name: "Reverse Lunge with Torso Rotation",
    });
    expect(await row("wind-sprints")).toMatchObject({ name: "Alternating Hanging Knee Raises" });
    // 0051 corrects the ball exercise to other, since its instructions need an exercise ball.
    expect((await row("crunch-legs-on-exercise-ball")).equipment).toBe("other");

    const swing = await env.DB.prepare(
      "SELECT json_array_length(instructions) AS en, json_array_length(instructions_de) AS de" +
        " FROM exercises WHERE id = 'one-arm-kettlebell-swings'",
    ).first();

    expect(swing).toEqual({ en: 3, de: 3 });
  });
});

describe("stretches in the API", () => {
  it("serves a stretch with English steps until German ones exist", async () => {
    const token = await userToken("stretch-read");
    const response = await send(token, "GET", "/api/exercises/cat-stretch?locale=de");

    const body = z
      .object({ display_name: z.string(), display_instructions: z.array(z.string()) })
      .parse(await response.json());

    expect(body.display_name).toBe("Katzenbuckel");
    expect(body.display_instructions[0]).toBe(
      "Position yourself on the floor on your hands and knees.",
    );
  });

  it("leaves no dangling foreign key", async () => {
    expect((await env.DB.prepare("PRAGMA foreign_key_check").all()).results).toEqual([]);
  });
});
