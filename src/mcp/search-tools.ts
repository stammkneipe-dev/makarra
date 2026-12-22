import { z } from "zod";
import { filteredExerciseRows } from "../db/exercises";
import { isEquipmentFree } from "../domain/exercise-needs";
import { gymShows, NO_GYM_FILTER } from "../domain/gyms";
import { activeGymFilter } from "../services/gyms";
import type { ExerciseListRow } from "../types";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { plural, READ_ONLY, toolResult } from "./tool-kit";

const searchInput = z.strictObject({
  query: z
    .string()
    .trim()
    .max(80)
    .optional()
    .describe("Part of the English or German name, case-insensitive"),
  muscle_group: z
    .string()
    .trim()
    .max(40)
    .optional()
    .describe("chest, back, shoulders, arms, core, legs, or cardio"),
  kind: z.enum(["strength", "bike", "cardio"]).optional(),
  gym: z
    .enum(["all", "active"])
    .default("all")
    .describe("active: only what the active gym's equipment and rules allow; own always stay"),
  limit: z.number().int().min(1).max(100).default(20),
});

function named(exercise: Readonly<ExerciseListRow>, needle: string | undefined): boolean {
  return (
    needle === undefined ||
    exercise.name.toLowerCase().includes(needle) ||
    (exercise.name_de?.toLowerCase().includes(needle) ?? false)
  );
}

/** The catalog row without instructions, which would flood the agent's context. */
function catalogEntry(exercise: Readonly<ExerciseListRow>) {
  return {
    id: exercise.id,
    name: exercise.name,
    name_de: exercise.name_de,
    muscle_group: exercise.muscle_group,
    kind: exercise.kind,
    measure: exercise.measure,
    equipment: exercise.equipment,
    equipment_free: isEquipmentFree(exercise),
    custom: exercise.user_id !== null,
  };
}

function searchExercisesTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "search_exercises",
    title: "Search exercises",
    description:
      "Finds exercises in the catalog and the user's own, own first, archived left out. Use the " +
      "returned id in other tools. kind strength has reps and weight_kg (or duration_s held for " +
      "measure time); cardio and bike have duration_s.",
    annotations: READ_ONLY,
    input: searchInput,
    run: async (input) => {
      // Own exercises first: a user who created one usually means it.
      const rows = await filteredExerciseRows(context.db, context.userId, {
        muscleGroup: input.muscle_group,
        kind: input.kind,
      });

      const filter =
        input.gym === "active" ? await activeGymFilter(context.db, context.userId) : NO_GYM_FILTER;

      const needle = input.query?.toLowerCase();
      const exercises = [];

      for (const row of rows) {
        if (exercises.length === input.limit) break;

        if (named(row, needle) && gymShows(row, filter)) exercises.push(catalogEntry(row));
      }

      return toolResult(plural(exercises.length, "exercise", "exercises") + " found.", {
        exercises,
      });
    },
  });
}

export const searchTools: readonly ToolRegistration[] = [searchExercisesTool];
