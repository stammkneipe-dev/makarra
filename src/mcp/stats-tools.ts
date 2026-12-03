import { z } from "zod";
import { findExercise } from "../db/exercises";
import { exerciseHistory, exerciseSets, latestExerciseSets } from "../db/stats";
import { personalBest } from "../domain/personal-best";
import { suggestProgression } from "../domain/progression";
import { bodyweightTrendFor } from "../routes/bodyweight";
import { progressionFor } from "../routes/progression-stats";
import { weekStatsFor } from "../routes/stats";
import { strengthLookup } from "../routes/training-support";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { plural, READ_ONLY, toolError, toolResult } from "./tool-kit";

const exerciseInput = z.strictObject({
  exercise_id: z.string().trim().min(1).max(80).describe("Id from search_exercises"),
});

const historyInput = exerciseInput.extend({
  limit: z.number().int().min(1).max(100).default(10).describe("Recent sessions to include"),
});

const weeksInput = z.strictObject({
  weeks: z.number().int().min(1).max(52).default(8),
  target: z.number().int().min(1).max(14).optional().describe("Defaults to the profile target"),
});

function exerciseProgressionTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_exercise_progression",
    title: "Exercise progression",
    description:
      "For one strength exercise: the next-session suggestion (add_weight, add_reps, repeat, or " +
      "no_history; weight_kg in kg) and the recent sessions with their sets, newest first.",
    annotations: READ_ONLY,
    input: historyInput,
    run: async (input) => {
      const id = input.exercise_id;
      const lookup = strengthLookup(await findExercise(context.db, id, context.userId), id);

      if (!lookup.found) return toolError(lookup.body.error.code, lookup.body.error.message);

      const [latest, history] = await Promise.all([
        latestExerciseSets(context.db, id, context.userId),
        exerciseHistory(context.db, id, context.userId, input.limit),
      ]);

      const suggestion = suggestProgression(latest);

      return toolResult(lookup.exercise.name + ": " + suggestion.kind + ".", {
        exercise_id: id,
        suggestion,
        history,
      });
    },
  });
}

function personalBestTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_personal_best",
    title: "Personal best",
    description:
      "For one strength exercise: heaviest set, most reps, and best estimated one-rep max " +
      "(Epley, kg), each with its date.",
    annotations: READ_ONLY,
    input: exerciseInput,
    run: async (input) => {
      const id = input.exercise_id;
      const lookup = strengthLookup(await findExercise(context.db, id, context.userId), id);

      if (!lookup.found) return toolError(lookup.body.error.code, lookup.body.error.message);

      const best = personalBest(id, await exerciseSets(context.db, id, context.userId));

      const weight =
        best.best_weight === null ? "none" : String(best.best_weight.weight_kg) + " kg";

      return toolResult(lookup.exercise.name + " best weight: " + weight + ".", { ...best });
    },
  });
}

function weekStatsTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_week_stats",
    title: "Week stats",
    description:
      "Sessions per ISO week (Monday to Sunday, Europe/Berlin), ending with the current week, " +
      "and whether each week met the strength-session target.",
    annotations: READ_ONLY,
    input: weeksInput,
    run: async (input) => {
      const stats = await weekStatsFor(context.db, context.userId, context.clock(), input);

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

function progressionTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_progression",
    title: "Progression overview",
    description:
      "Every strength exercise trained in the last weeks (ISO weeks, Europe/Berlin): latest and " +
      "first best set (kg, reps), session count, and the next-session suggestion.",
    annotations: READ_ONLY,
    input: z.strictObject({ weeks: z.number().int().min(1).max(52).default(8) }),
    run: async (input) => {
      const overview = await progressionFor(
        context.db,
        context.userId,
        context.clock(),
        input.weeks,
      );

      return toolResult(plural(overview.exercises.length, "exercise", "exercises") + " trained.", {
        ...overview,
      });
    },
  });
}

function bodyweightTrendTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_bodyweight_trend",
    title: "Bodyweight trend",
    description:
      "Weigh-ins (kg) of the last weeks up to today in Europe/Berlin, with the change in kg and " +
      "the slope in kg per week.",
    annotations: READ_ONLY,
    input: z.strictObject({ weeks: z.number().int().min(1).max(104).default(26) }),
    run: async (input) => {
      const now = context.clock();
      const trend = await bodyweightTrendFor(context.db, context.userId, now, input.weeks);

      return toolResult(plural(trend.points.length, "weigh-in", "weigh-ins") + ".", { ...trend });
    },
  });
}

export const statsTools: readonly ToolRegistration[] = [
  exerciseProgressionTool,
  personalBestTool,
  weekStatsTool,
  progressionTool,
  bodyweightTrendTool,
];
