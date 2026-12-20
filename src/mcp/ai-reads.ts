import type { CallToolResult } from "@modelcontextprotocol/server";
import { z } from "zod";
import { berlinToday } from "../domain/dates";
import { readTools } from "./read-tools";
import { programTools } from "./program-tools";
import { planTools } from "./plan-tools";
import { bodyweightTrendTool, weekStatsTool } from "./overview-tools";
import type { ToolContext, ToolRegistry } from "./tool-kit";

const names = z.enum([
  "list_programs",
  "get_program_progress",
  "list_ready_workouts",
  "list_plans",
  "get_week_stats",
  "get_bodyweight_trend",
  "list_sessions",
  "search_exercises",
]);

export const readRequest = z.strictObject({
  read: names,
  query: z.string().max(80).optional(),
  date: z.iso.date().optional(),
});

const target = z
  .object({
    reps: z.number(),
    duration_s: z.number().nullable(),
    weight_kg: z.number().nullable(),
    rest_seconds: z.number(),
  })
  .transform((set) => ({
    ...(set.duration_s === null ? { reps: set.reps } : { seconds: set.duration_s }),
    kg: set.weight_kg ?? undefined,
    rest: set.rest_seconds,
  }));

const planned = z.object({
  id: z.string(),
  planned_on: z.string(),
  title: z.string(),
  status: z.string(),
  program_run_id: z.string().nullable(),
  exercises: z.array(
    z.object({ exercise_id: z.string(), exercise_display_name: z.string(), sets: z.array(target) }),
  ),
});

const calendar = z.object({ plans: z.array(planned) });

function argumentsFor(context: ToolContext, request: Readonly<z.infer<typeof readRequest>>) {
  if (request.read === "search_exercises") return { query: request.query };

  if (request.read === "list_plans")
    return { detail: true, from: request.date ?? berlinToday(context.clock()), to: request.date };

  return {};
}

/** A read result as the model sees it: at most 12 000 chars; list_plans without noise. */
export function compactRead(
  name: string,
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the MCP SDK result type is deeply mutable JSON.
  result: Readonly<CallToolResult>,
): string {
  if (result.isError === true)
    return JSON.stringify(result.structuredContent ?? {}).slice(0, 12000);

  if (name === "list_plans") {
    const parsedPlans = calendar.safeParse(result.structuredContent);

    if (!parsedPlans.success) return JSON.stringify(result.structuredContent ?? {}).slice(0, 12000);
    const content = JSON.stringify(parsedPlans.data);

    return content.length <= 12000
      ? content
      : "Too many workouts. Request list_plans with from and to YYYY-MM-DD.";
  }

  return JSON.stringify(result.structuredContent ?? {}).slice(0, 12000);
}

/** Project only these inputs, never the MCP owner selector or its default from a caller. */
export async function readCoachTool(
  context: ToolContext,
  request: Readonly<z.infer<typeof readRequest>>,
): Promise<string> {
  const calls: (() => Promise<string>)[] = [];

  const registry: ToolRegistry = {
    add(spec) {
      if (spec.name !== request.read || spec.annotations.readOnlyHint !== true) return;
      calls.push(async () => {
        const args = argumentsFor(context, request);

        const parsed = await spec.input["~standard"].validate(args);

        if (parsed.issues !== undefined) return "Invalid input";

        return compactRead(spec.name, await spec.run(parsed.value));
      });
    },
  };

  for (const register of [
    ...readTools,
    ...programTools,
    ...planTools,
    weekStatsTool,
    bodyweightTrendTool,
  ])
    register(registry, context);

  return (await calls[0]?.()) ?? "Unavailable";
}
