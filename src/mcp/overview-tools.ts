import { z } from "zod";
import { bodyweightTrendFor } from "../services/bodyweight";
import { weekStatsFor } from "../services/stats";
import { dataOwner, ownerInput } from "./owner";
import type { ToolContext, ToolRegistry } from "./tool-kit";
import { plural, READ_ONLY, toolError, toolResult } from "./tool-kit";

/** Read tools that also take `owner`: the overview a viewer of a shared log gets (#81). */

const weeksInput = z.strictObject({
  weeks: z.number().int().min(1).max(52).default(8),
  target: z.number().int().min(1).max(14).optional().describe("Defaults to the profile target"),
  owner: ownerInput,
});

export function weekStatsTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_week_stats",
    title: "Week stats",
    description:
      "Sessions per ISO week (Monday to Sunday, Europe/Berlin), ending with the current week, " +
      "and whether each week met the strength-session target. With owner, the weeks of a user " +
      "who shares their training log.",
    annotations: READ_ONLY,
    input: weeksInput,
    run: async (input) => {
      const owner = await dataOwner(context, input.owner, "training");

      if (!owner.ok) return owner.refusal;

      const stats = await weekStatsFor(context.db, owner.userId, context.clock(), input);

      if (stats === undefined) return toolError("not_found", "No profile.");

      let met = 0;

      for (const week of stats.weeks) if (week.met_target) met += 1;

      return toolResult(
        String(met) + " of " + plural(stats.weeks.length, "week", "weeks") + " met the target.",
        { ...stats },
      );
    },
  });
}

export function bodyweightTrendTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_bodyweight_trend",
    title: "Bodyweight trend",
    description:
      "Weigh-ins (kg) of the last weeks up to today in Europe/Berlin, with the change in kg and " +
      "the slope in kg per week. With owner, the trend of a user who shares their bodyweight.",
    annotations: READ_ONLY,
    input: z.strictObject({
      weeks: z.number().int().min(1).max(104).default(26),
      owner: ownerInput,
    }),
    run: async (input) => {
      const owner = await dataOwner(context, input.owner, "bodyweight");

      if (!owner.ok) return owner.refusal;

      const now = context.clock();
      const trend = await bodyweightTrendFor(context.db, owner.userId, now, input.weeks);

      return toolResult(plural(trend.points.length, "weigh-in", "weigh-ins") + ".", { ...trend });
    },
  });
}
