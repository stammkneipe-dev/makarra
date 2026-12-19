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

export const readRequest = z.strictObject({ read: names, query: z.string().max(80).optional() });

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
        const args =
          request.read === "search_exercises"
            ? { query: request.query }
            : request.read === "list_plans"
              ? { detail: true, from: berlinToday(context.clock()) }
              : {};

        const parsed = await spec.input["~standard"].validate(args);

        if (parsed.issues !== undefined) return "Invalid input";
        const result = await spec.run(parsed.value);

        return JSON.stringify(result.structuredContent ?? {}).slice(0, 12000);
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
