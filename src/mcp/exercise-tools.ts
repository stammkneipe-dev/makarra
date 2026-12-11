import { z } from "zod";
import { findExercise } from "../db/exercises";
import { localizeExercise } from "../domain/exercise-locale";
import { findExerciseSettings } from "../db/exercise-settings";
import { mcpExerciseCreateSchema } from "../exercise-schemas";
import { createOwnExercise } from "../services/own-exercises";
import { exerciseIdSchema } from "../set-schemas";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { issueText, plural, READ_ONLY, toolError, toolResult, WRITE } from "./tool-kit";

function createExerciseTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "create_exercise",
    title: "Create own exercise",
    description:
      "Creates one of the user's own exercises. Call search_exercises first; a name that is in " +
      "the catalog is refused with the catalog id. muscles: one primary muscle id (chest, back, " +
      "shoulders, biceps, triceps, forearms, quads, hamstrings, glutes, calves, abs), up to three " +
      "secondary. Cardio has no muscles. equipment: barbell, dumbbell, kettlebell, cable, machine, " +
      "bodyweight, band, or other. measure time for a hold (plank, wall sit): sets count seconds.",
    annotations: WRITE,
    input: mcpExerciseCreateSchema,
    run: async (input) => {
      const outcome = await createOwnExercise(
        context.db,
        input,
        context.userId,
        new Date(context.clock()).toISOString(),
      );

      if (!outcome.ok) {
        const { code, message, details } = outcome.body.error;
        const id = details?.id === undefined ? "" : " Existing id " + details.id + ".";
        const issues = details?.issues === undefined ? "" : " " + issueText(details.issues);

        return toolError(code, message + id + issues);
      }

      const exercise = localizeExercise(outcome.exercise, context.locale);

      return toolResult("Created " + exercise.name + ", id " + exercise.id + ".", { ...exercise });
    },
  });
}

function exerciseSettingsTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_exercise_settings",
    title: "Machine settings of an exercise",
    description:
      "The machine settings the user remembers for one catalog or own exercise, in display " +
      "order, e.g. label Sitz, value 4. Empty when none are stored. Only the app writes them.",
    annotations: READ_ONLY,
    input: z.strictObject({ exercise_id: exerciseIdSchema }),
    run: async (input) => {
      const exercise = await findExercise(context.db, input.exercise_id, context.userId);

      if (exercise === undefined) return toolError("not_found", "No such exercise.");

      const settings = await findExerciseSettings(context.db, context.userId, exercise.id);

      return toolResult(
        plural(settings.settings.length, "setting", "settings") + " for " + exercise.name + ".",
        { ...settings },
      );
    },
  });
}

export const exerciseTools: readonly ToolRegistration[] = [
  createExerciseTool,
  exerciseSettingsTool,
];
