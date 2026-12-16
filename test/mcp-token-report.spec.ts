import { describe, expect, it } from "vitest";
import { z } from "zod";

import { callTool, initialize, rpc } from "./mcp-flow";
import { createPlan } from "./plan-flow";
import { createStrength, send, userToken } from "./training-flow";

// Measures what an agent pays for the MCP surface: the tools/list payload, the
// server instructions, and representative read calls. Tokens are estimated as
// chars / 4 (no tokenizer dependency); each line is a before/after diff.

const GLOBAL_EXERCISE_ID = "barbell-squat";

const TOOLS_LIST = z.object({ tools: z.array(z.unknown()) });

const IdSchema = z.object({ id: z.string() });

const SESSION_SUMMARY = z.strictObject({
  id: z.string(),
  type: z.string(),
  performed_on: z.string(),
  notes: z.string().optional(),
  exercise_count: z.number().optional(),
  set_count: z.number().optional(),
  duration_min: z.number().optional(),
  distance_km: z.number().optional(),
  distance_m: z.number().optional(),
  pool_length_m: z.number().optional(),
  kcal: z.number().optional(),
});

type Json = string | number | boolean | null | readonly Json[] | { readonly [key: string]: Json };

interface Cost {
  readonly chars: number;
  readonly tokens: number;
}

function cost(text: string): Cost {
  return { chars: text.length, tokens: Math.ceil(text.length / 4) };
}

function line(label: string, text: string): string {
  const { chars, tokens } = cost(text);

  return label.padEnd(28) + String(chars).padStart(8) + String(tokens).padStart(8);
}

function report(label: string, value: Json): void {
  console.warn("TOKENS " + line(label, JSON.stringify(value)));
}

function day(offset: number): string {
  const date = new Date();

  date.setUTCDate(date.getUTCDate() - offset);

  return date.toISOString().slice(0, 10);
}

interface BigExercise {
  readonly exercise_id: string;
  readonly notes: string;
  readonly superset: number | null;
  readonly warmup_sets: readonly { readonly reps: number; readonly weight_kg: number }[];
  readonly sets: readonly { readonly reps: number; readonly weight_kg: number }[];
}

async function bigSession(token: string): Promise<string> {
  const exercises: BigExercise[] = [];

  for (let index = 0; index < 8; index += 1)
    exercises.push({
      exercise_id: GLOBAL_EXERCISE_ID,
      notes: "Keep the back tight, brace before the descent.",
      superset: index % 2 === 0 ? 1 : null,
      warmup_sets: [{ reps: 10, weight_kg: 40 }],
      sets: [
        { reps: 8, weight_kg: 80 },
        { reps: 8, weight_kg: 85 },
        { reps: 6, weight_kg: 90 },
        { reps: 6, weight_kg: 90 },
      ],
    });

  const response = await send(
    token,
    "POST",
    "/api/sessions",
    JSON.stringify({
      type: "strength",
      performed_on: day(1),
      notes: "Big lower body day, felt strong.",
      exercises,
    }),
  );

  return IdSchema.parse(await response.json()).id;
}

function weighIn(token: string, offset: number): Promise<Response> {
  return send(
    token,
    "POST",
    "/api/bodyweight",
    JSON.stringify({ measured_on: day(offset), weight_kg: 82 + offset / 10 }),
  );
}

async function seed(token: string): Promise<string> {
  await Promise.all(
    Array.from({ length: 20 }, (_, index) => createStrength(token, day(index + 1))),
  );

  const big = await bigSession(token);

  await Promise.all(Array.from({ length: 26 }, (_, index) => weighIn(token, index)));
  await Promise.all(Array.from({ length: 5 }, (_, index) => createPlan(token, day(index))));

  return big;
}

async function toolCalls(token: string, big: string): Promise<void> {
  const calls: readonly (readonly [string, string])[] = [
    ["list_sessions", "{}"],
    ["get_session", JSON.stringify({ id: big })],
    ["search_exercises", '{"limit":100}'],
    ["get_week_stats", "{}"],
    ["get_bodyweight_trend", "{}"],
    ["list_plans", "{}"],
    ["list_templates", "{}"],
    ["list_programs", "{}"],
    ["get_program_progress", "{}"],
    ["get_progression", "{}"],
    ["get_muscle_volume", "{}"],
    ["get_profile", "{}"],
  ];

  const results = await Promise.all(
    calls.map(async ([name, args]) => ({ name, result: await callTool(token, name, args) })),
  );

  for (const { name, result } of results) {
    report(name + ".all", result);
    report(name + ".text", result.content.map((block) => block.text).join("\n"));
  }
}

async function compareLists(token: string): Promise<void> {
  const names = ["list_sessions", "list_plans", "list_programs"];

  const rows = await Promise.all(
    names.map(async (name) => {
      const [summary, detail] = await Promise.all([
        callTool(token, name, "{}"),
        callTool(token, name, '{"detail":true}'),
      ]);

      return {
        name,
        summary: cost(JSON.stringify(summary)).tokens,
        detail: cost(JSON.stringify(detail)).tokens,
      };
    }),
  );

  for (const row of rows) {
    console.warn("TOKENS compare " + row.name.padEnd(18) + row.summary + " vs " + row.detail);
    expect(row.summary * 3).toBeLessThan(row.detail);
  }
}

describe("mcp token report", () => {
  it("prints payload sizes and keeps list views far below full detail", async () => {
    const token = await userToken("mcp-token-report");
    const big = await seed(token);
    const init = await initialize(token);

    report("initialize.instructions", z.string().default("").parse(init.instructions));

    const tools = TOOLS_LIST.parse(await rpc(token, "tools/list", "{}"));

    report("tools/list", tools);
    console.warn("TOKENS tools/list count        " + String(tools.tools.length));

    for (const tool of tools.tools) {
      const name = z.object({ name: z.string() }).parse(tool).name;

      console.warn("TOKENS tool " + line(name, JSON.stringify(tool)));
    }

    await toolCalls(token, big);
    await compareLists(token);

    const listed = await callTool(token, "list_sessions", "{}");

    const sessions = z
      .object({ sessions: z.array(SESSION_SUMMARY) })
      .parse(listed.structuredContent);

    expect(sessions.sessions.length).toBe(20);
  });
});
