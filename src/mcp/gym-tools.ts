import { z } from "zod";
import { activeGym, findGym, listGyms, updateGym } from "../db/gyms";
import { gymPatchSchema } from "../gym-schemas";
import { gymNameTaken, patchedGym } from "../services/gyms";
import { searchTools } from "./search-tools";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { plural, READ_ONLY, toolError, toolResult, WRITE } from "./tool-kit";

function listGymsTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "list_gyms",
    title: "List gyms",
    description:
      "The user's gyms, active first: equipment_detail (equipment ids such as dumbbells, " +
      "flat_bench, lat_pulldown, leg_press), weights (kg ranges min/max/step per equipment, " +
      "optionally per exercise_id), exercise_allow and exercise_deny (exercise ids). The active " +
      "gym filters search_exercises with gym: active and rounds progression to its loads.",
    annotations: READ_ONLY,
    input: z.strictObject({}),
    run: async () => {
      const gyms = await listGyms(context.db, context.userId);

      return toolResult(plural(gyms.length, "gym", "gyms") + ".", { gyms });
    },
  });
}

const updateInput = gymPatchSchema.and(
  z.strictObject({
    gym_id: z.string().trim().min(1).max(80).optional().describe("Default: the active gym"),
  }),
);

function updateGymTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "update_gym",
    title: "Update gym",
    description:
      "Changes one gym; omitted fields stay, given lists replace the old ones. equipment_detail " +
      "is the full list of equipment ids; weights the full list of ranges; exercise_allow shows " +
      "an exercise without its equipment, exercise_deny hides it everywhere. An exercise is " +
      "never in both.",
    annotations: { ...WRITE, idempotentHint: true },
    input: updateInput,
    run: async (input) => {
      const { gym_id: gymId, ...patch } = input;

      const gym =
        gymId === undefined
          ? await activeGym(context.db, context.userId)
          : await findGym(context.db, gymId, context.userId);

      if (gym === undefined) return toolError("not_found", "No such gym.");

      const updated = patchedGym(gym, patch);

      if (updated.exercise_allow.some((id) => updated.exercise_deny.includes(id)))
        return toolError("validation", "An exercise is either allowed or denied.");

      const saved = await updateGym(context.db, updated, context.userId);

      if (!saved) return toolError("conflict", gymNameTaken().error.message);

      return toolResult("Updated " + updated.name + ".", updated);
    },
  });
}

export const gymTools: readonly ToolRegistration[] = [...searchTools, listGymsTool, updateGymTool];
