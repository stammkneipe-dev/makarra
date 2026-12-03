import { findProfile, updateProfile } from "../db/account";
import { insertBodyweight } from "../db/bodyweight";
import { dateTaken } from "../routes/bodyweight";
import { bodyweightCreateSchema, profilePatchSchema } from "../schemas";
import type { Bodyweight } from "../types";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { toolError, toolResult, WRITE } from "./tool-kit";

function logBodyweightTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "log_bodyweight",
    title: "Log bodyweight",
    description:
      "Records one weigh-in: weight_kg in kg (30 to 300), measured_on YYYY-MM-DD (Europe/Berlin). " +
      "One per day; a taken day is refused with the existing entry's id.",
    annotations: WRITE,
    input: bodyweightCreateSchema,
    run: async (input) => {
      const entry: Bodyweight = {
        id: crypto.randomUUID(),
        measured_on: input.measured_on,
        weight_kg: input.weight_kg,
        notes: input.notes ?? null,
        created_at: new Date().toISOString(),
      };

      const inserted = await insertBodyweight(context.db, entry, context.userId);

      if (!inserted) {
        const taken = await dateTaken(context.db, entry.measured_on, context.userId);
        const id = taken.error.details?.id;

        return toolError("conflict", taken.error.message + (id === undefined ? "" : " id " + id));
      }

      return toolResult(
        "Logged " + String(entry.weight_kg) + " kg on " + entry.measured_on + ".",
        entry,
      );
    },
  });
}

function updateProfileTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "update_profile",
    title: "Update profile",
    description:
      "Changes display_name, height_cm (cm, null clears it), or weekly_strength_target " +
      "(strength sessions per week, 1 to 14). Omitted fields stay.",
    annotations: { ...WRITE, idempotentHint: true },
    input: profilePatchSchema,
    run: async (input) => {
      const profile = await findProfile(context.db, context.userId);

      if (profile === undefined) return toolError("not_found", "No profile.");

      await updateProfile(context.db, profile, context.userId, input, new Date().toISOString());

      const updated = await findProfile(context.db, context.userId);

      return toolResult("Profile updated.", { ...updated });
    },
  });
}

export const writeTools: readonly ToolRegistration[] = [logBodyweightTool, updateProfileTool];
