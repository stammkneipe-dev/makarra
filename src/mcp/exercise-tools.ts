import { mcpExerciseCreateSchema } from "../exercise-schemas";
import { createOwnExercise } from "../routes/exercise-support";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { issueText, toolError, toolResult, WRITE } from "./tool-kit";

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

      const { exercise } = outcome;

      return toolResult("Created " + exercise.name + ", id " + exercise.id + ".", { ...exercise });
    },
  });
}

export const exerciseTools: readonly ToolRegistration[] = [createExerciseTool];
