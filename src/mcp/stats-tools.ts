import { z } from "zod";
import { findExercise } from "../db/exercises";
import { exerciseHistory, exerciseSets, latestExerciseSets } from "../db/stats";
import { personalBest } from "../domain/personal-best";
import { suggestProgression } from "../domain/progression";
import { exerciseLadder } from "../services/gyms";
import { progressionFor } from "../services/stats";
import { strengthLookup } from "../services/training";
import { bodyweightTrendTool, weekStatsTool } from "./overview-tools";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { plural, READ_ONLY, toolError, toolResult } from "./tool-kit";

const exerciseInput = z.strictObject({
  exercise_id: z.string().trim().min(1).max(80).describe("Id from search_exercises"),
});

const historyInput = exerciseInput.extend({
  limit: z.number().int().min(1).max(100).default(10).describe("Recent sessions to include"),
});

function exerciseProgressionTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_exercise_progression",
    title: "Exercise progression",
    description:
      "For one strength exercise: the next-session suggestion (add_weight, add_reps, repeat, or " +
      "no_history; weight_kg in kg, rounded to the loads the active gym has; on a time exercise repeat sets carry duration_s, 5 s longer) " +
      "and the recent sessions with their sets, newest first.",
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

      const suggestion = suggestProgression(
        latest,
        await exerciseLadder(context.db, context.userId, lookup.exercise),
      );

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
      "For one strength exercise: heaviest set, most reps, best estimated one-rep max " +
      "(Epley, kg), and on a time exercise the longest hold (best_duration, seconds), each with " +
      "its date.",
    annotations: READ_ONLY,
    input: exerciseInput,
    run: async (input) => {
      const id = input.exercise_id;
      const lookup = strengthLookup(await findExercise(context.db, id, context.userId), id);

      if (!lookup.found) return toolError(lookup.body.error.code, lookup.body.error.message);

      const best = personalBest(id, await exerciseSets(context.db, id, context.userId));

      const weight =
        best.best_weight === null ? "none" : String(best.best_weight.weight_kg) + " kg";

      const held = best.best_duration;

      const text =
        held === null
          ? " best weight: " + weight + "."
          : " longest hold: " + String(held.duration_s) + " s.";

      return toolResult(lookup.exercise.name + text, { ...best });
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
        context.locale,
      );

      return toolResult(plural(overview.exercises.length, "exercise", "exercises") + " trained.", {
        ...overview,
      });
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
