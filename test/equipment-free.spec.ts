import { describe, expect, it } from "vitest";
import { z } from "zod";

import { structured } from "./mcp-flow";
import { ExerciseSchema, send, userToken } from "./training-flow";

const SummarySchema = ExerciseSchema.omit({
  instructions: true,
  instructions_de: true,
  display_instructions: true,
});

const SummaryListSchema = z.object({ exercises: z.array(SummarySchema) });
const FullListSchema = z.object({ exercises: z.array(ExerciseSchema) });

const McpSearchSchema = z.object({
  exercises: z.array(z.object({ id: z.string(), equipment_free: z.boolean() })),
});

const FREE = [
  "pushups",
  "plank",
  "bodyweight-squat",
  "incline-push-up",
  "push-ups-close-triceps-position",
  "body-up",
  "chin-to-chest-stretch",
  "mountain-climbers",
  "bodyweight-walking-lunge",
];

const NOT_FREE = [
  "bench-dips",
  "pullups",
  "chin-up",
  "v-bar-pullup",
  "wide-grip-rear-pull-up",
  "hanging-leg-raise",
  "hanging-pike",
  "dips-triceps-version",
  "decline-crunch",
  "bench-jump",
  "flat-bench-lying-leg-raise",
  "decline-push-up",
  "inverted-row",
  "scapular-pull-up",
  "rowing-machine",
  "ergometer",
  "barbell-bench-press-medium-grip",
  "ez-bar-curl",
  "ball-leg-curl",
  "dumbbell-bicep-curl",
];

async function detailFlag(token: string, id: string): Promise<boolean> {
  const response = await send(token, "GET", "/api/exercises/" + id);

  expect(response.status).toBe(200);

  return ExerciseSchema.parse(await response.json()).equipment_free === true;
}

async function summaryFlags(token: string, query = ""): Promise<Map<string, boolean>> {
  const response = await send(token, "GET", "/api/exercises?fields=summary" + query);

  expect(response.status).toBe(200);
  const flags = new Map<string, boolean>();

  for (const exercise of SummaryListSchema.parse(await response.json()).exercises)
    flags.set(exercise.id, exercise.equipment_free === true);

  return flags;
}

describe("exercise equipment_free list flags", () => {
  it("is true only for explicit no-gear bodyweight strength and false for gear rows", async () => {
    const token = await userToken("equipment-free-flags");
    const summary = await summaryFlags(token);

    for (const id of FREE) expect(summary.get(id)).toBe(true);

    for (const id of NOT_FREE) expect(summary.get(id)).toBe(false);
  });

  it("matches on the full list", async () => {
    const token = await userToken("equipment-free-full");
    const summary = await summaryFlags(token);
    const full = await send(token, "GET", "/api/exercises");

    expect(full.status).toBe(200);
    const flags = new Map<string, boolean>();

    for (const exercise of FullListSchema.parse(await full.json()).exercises)
      flags.set(exercise.id, exercise.equipment_free === true);

    expect(flags).toEqual(summary);
  });
});

describe("exercise equipment_free detail rows", () => {
  it("is present on detail responses", async () => {
    const token = await userToken("equipment-free-detail");

    const cases = [
      ["pushups", true],
      ["bench-dips", false],
      ["rowing-machine", false],
    ] as const;

    const [push, dips, rowing] = await Promise.all(cases.map(([id]) => detailFlag(token, id)));

    expect([push, dips, rowing]).toEqual(cases.map(([, expected]) => expected));
  });

  it("is present on MCP search_exercises rows", async () => {
    const token = await userToken("equipment-free-mcp");

    const query = async (needle: string) =>
      McpSearchSchema.parse(
        await structured(token, "search_exercises", JSON.stringify({ query: needle, limit: 100 })),
      ).exercises;

    const push = await query("pushups");

    expect(push.find((row) => row.id === "pushups")?.equipment_free).toBe(true);

    const [dips, rowing] = await Promise.all([query("bench dips"), query("rowing machine")]);

    expect(dips.find((row) => row.id === "bench-dips")?.equipment_free).toBe(false);
    expect(rowing.find((row) => row.id === "rowing-machine")?.equipment_free).toBe(false);
  });
});
