import { describe, expect, it } from "vitest";
import { z } from "zod";

import { structured } from "./mcp-flow";
import { ExerciseSchema, GLOBAL_EXERCISE_ID, send, userToken } from "./training-flow";

const SummarySchema = ExerciseSchema.omit({
  instructions: true,
  instructions_de: true,
  display_instructions: true,
});

const SummaryListSchema = z.object({ exercises: z.array(SummarySchema) });

const FullListSchema = z.object({ exercises: z.array(ExerciseSchema) });

const SearchSchema = z.object({
  exercises: z.array(
    z.strictObject({
      id: z.string(),
      name: z.string(),
      name_de: z.string().nullable(),
      muscle_group: z.string(),
      kind: z.string(),
      measure: z.string(),
      equipment: z.string().nullable(),
      equipment_free: z.boolean(),
      custom: z.boolean(),
    }),
  ),
});

async function listBody(token: string, query: string): Promise<string> {
  const response = await send(token, "GET", "/api/exercises" + query);

  expect(response.status).toBe(200);

  return response.text();
}

describe("GET /api/exercises?fields=summary", () => {
  it("lists the catalog without steps, smaller than the full list", async () => {
    const token = await userToken("summary-list");
    const full = await listBody(token, "");
    const slim = await listBody(token, "?fields=summary");
    const { exercises } = SummaryListSchema.parse(JSON.parse(slim));

    expect(exercises.length).toBe(FullListSchema.parse(JSON.parse(full)).exercises.length);
    expect(exercises.length).toBeGreaterThan(700);
    expect(slim).not.toContain('"instructions"');
    expect(slim.length * 3).toBeLessThan(full.length);
  });

  it("names the exercise in the request's language", async () => {
    const token = await userToken("summary-locale");
    const slim = await listBody(token, "?fields=summary&locale=de");
    const { exercises } = SummaryListSchema.parse(JSON.parse(slim));
    const names = new Map<string, string>();

    for (const exercise of exercises) names.set(exercise.id, exercise.display_name);

    expect(names.get(GLOBAL_EXERCISE_ID)).toBe("Kniebeuge mit Langhantel");
  });

  it("keeps the full rows by default and on the detail endpoint", async () => {
    const token = await userToken("summary-default");
    const { exercises } = FullListSchema.parse(JSON.parse(await listBody(token, "")));
    const steps = new Map<string, string[]>();

    for (const exercise of exercises) steps.set(exercise.id, exercise.instructions);
    const detail = await send(token, "GET", "/api/exercises/" + GLOBAL_EXERCISE_ID);
    const { instructions } = ExerciseSchema.parse(await detail.json());

    expect(instructions.length).toBeGreaterThan(0);
    expect(steps.get(GLOBAL_EXERCISE_ID)).toEqual(instructions);
  });

  it("rejects an unknown fields value", async () => {
    const token = await userToken("summary-bad");

    expect((await send(token, "GET", "/api/exercises?fields=steps")).status).toBe(400);
  });
});

describe("mcp search_exercises", () => {
  it("finds by part of the name and stops at limit", async () => {
    const token = await userToken("search-limit");
    const args = JSON.stringify({ query: "CURL", limit: 3 });
    const { exercises } = SearchSchema.parse(await structured(token, "search_exercises", args));

    expect(exercises).toHaveLength(3);

    for (const exercise of exercises) expect(exercise.name.toLowerCase()).toContain("curl");
  });

  it("filters by kind and muscle group", async () => {
    const token = await userToken("search-kind");
    const args = JSON.stringify({ kind: "strength", muscle_group: "arms", limit: 100 });
    const { exercises } = SearchSchema.parse(await structured(token, "search_exercises", args));

    expect(exercises.length).toBeGreaterThan(0);

    for (const exercise of exercises)
      expect(exercise).toMatchObject({ kind: "strength", muscle_group: "arms" });
  });

  it("matches German names case-insensitively, umlauts too", async () => {
    const token = await userToken("search-umlaut");
    const args = JSON.stringify({ query: "überkopf", limit: 100 });
    const { exercises } = SearchSchema.parse(await structured(token, "search_exercises", args));

    expect(exercises.some((exercise) => exercise.name_de?.includes("Überkopf") === true)).toBe(
      true,
    );
  });
});
