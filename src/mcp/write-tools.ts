import { findProfile, updateProfile } from "../db/account";
import { insertBodyweight } from "../db/bodyweight";
import { swimPace } from "../domain/swim";
import { dateTaken } from "../services/bodyweight";
import { logSession } from "../services/sessions";
import {
  bodyweightCreateSchema,
  profilePatchSchema,
  strengthCreateSchema,
  swimCreateSchema,
} from "../schemas";
import type { Bodyweight } from "../types";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { plural, toolError, toolResult, WRITE } from "./tool-kit";

function logBodyweightTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "log_bodyweight",
    title: "Log bodyweight",
    description:
      "Records one weigh-in: weight_kg and measured_on. One per day; a taken day is refused " +
      "with the existing entry's id.",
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
      "Records one swim: duration_min, optional distance_m, pool_length_m (null in open water), " +
      "kcal, notes, performed_on. Repeat client_request_id to retry safely.",
    annotations: WRITE,
    input: swimCreateSchema,
    run: async (input) => {
      const logged = await logSession(
        context.db,
        { ...input, type: "swim" },
        context.userId,
        context.locale,
      );

      if (!logged.ok) return toolError(logged.body.error.code, logged.body.error.message);

      if (logged.replay) return toolResult("Swim already logged.", { ...logged.session });

      const pace = swimPace(input.duration_min, input.distance_m ?? null);
      const tail = pace === null ? "." : ", " + pace + " /100 m.";

      return toolResult("Logged a swim on " + input.performed_on + tail, { ...logged.session });
    },
  });
}

function logStrengthTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "log_strength_session",
    title: "Log a strength workout",
    description:
      "Records a finished strength workout: performed_on and exercises, each with an exercise_id " +
      "from search_exercises, sets, optional warmup_sets, notes, and superset. Strength sets have " +
      "reps and weight_kg, time sets duration_s, cardio duration_s with optional distance_m and " +
      "level. Optional plan_id marks that plan done. Repeat client_request_id to retry safely.",
    annotations: WRITE,
    input: strengthCreateSchema,
    run: async (input) => {
      const { plan_id: planId, ...strength } = input;

      const logged = await logSession(
        context.db,
        { ...strength, type: "strength" },
        context.userId,
        context.locale,
        planId === undefined ? undefined : { planId, clock: context.clock },
      );

      if (!logged.ok) return toolError(logged.body.error.code, logged.body.error.message);

      if (logged.replay)
        return toolResult("Strength session already logged.", { ...logged.session });

      const exercises = logged.session.type === "strength" ? logged.session.exercises.length : 0;
      const done = planId === undefined ? "" : " Plan " + planId + " is done.";

      return toolResult(
        "Logged a strength session on " +
          logged.session.performed_on +
          " with " +
          plural(exercises, "exercise", "exercises") +
          "." +
          done,
        { ...logged.session },
      );
    },
  });
}

export const writeTools: readonly ToolRegistration[] = [
  logBodyweightTool,
  updateProfileTool,
  logSwimTool,
  logStrengthTool,
];
