import { findProfile, updateProfile } from "../db/account";
import { insertBodyweight } from "../db/bodyweight";
import { findSession, findSessionByRequest, insertSession } from "../db/sessions";
import { swimPace } from "../domain/swim";
import { dateTaken } from "../services/bodyweight";
import { bodyweightCreateSchema, profilePatchSchema, swimCreateSchema } from "../schemas";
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

function logSwimTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "log_swim",
    title: "Log a swim",
    description:
      "Records one swim session: duration_min (1 to 600), optional distance_m in whole meters, " +
      "pool_length_m (whole meters, 10 to 100; 25 or 50 are the usual pools; null or omitted in " +
      "open water), kcal (0 to 10000), notes, performed_on YYYY-MM-DD (Europe/Berlin). Repeat " +
      "client_request_id to make a retry safe.",
    annotations: WRITE,
    input: swimCreateSchema,
    run: async (input) => {
      const requestId = input.client_request_id;

      const replay =
        requestId === undefined
          ? undefined
          : await findSessionByRequest(context.db, requestId, context.userId, context.locale);

      if (replay !== undefined) return toolResult("Swim already logged.", { ...replay });

      const id = crypto.randomUUID();

      await insertSession(context.db, {
        id,
        userId: context.userId,
        clientRequestId: requestId ?? null,
        performedOn: input.performed_on,
        notes: input.notes ?? null,
        nowIso: new Date().toISOString(),
        type: "swim",
        durationMin: input.duration_min,
        distanceM: input.distance_m ?? null,
        poolLengthM: input.pool_length_m ?? null,
        kcal: input.kcal ?? null,
      });

      const session = await findSession(context.db, id, context.userId, context.locale);
      const pace = swimPace(input.duration_min, input.distance_m ?? null);
      const tail = pace === null ? "." : ", " + pace + " /100 m.";

      return toolResult("Logged a swim on " + input.performed_on + tail, { ...session });
    },
  });
}

export const writeTools: readonly ToolRegistration[] = [
  logBodyweightTool,
  updateProfileTool,
  logSwimTool,
];
