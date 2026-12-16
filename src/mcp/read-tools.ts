import { z } from "zod";
import { findProfile } from "../db/account";
import { allExerciseSettings } from "../db/exercise-settings";
import { filteredExerciseRows } from "../db/exercises";
import { findSession, listSessions } from "../db/sessions";
import { sessionListQuerySchema } from "../schemas";
import type { ExerciseListRow, ExerciseSetting } from "../types";
import { dataOwner, ownerInput } from "./owner";
import { sessionDetail, sessionSummary, type SessionView } from "./session-view";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { plural, READ_ONLY, toolError, toolResult } from "./tool-kit";

const noInput = z.strictObject({});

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
    custom: exercise.user_id !== null,
  };
}

/** The caller's settings lists by exercise id (#94). */
async function settingsByExercise(context: ToolContext): Promise<Map<string, ExerciseSetting[]>> {
  const byExercise = new Map<string, ExerciseSetting[]>();

  for (const list of await allExerciseSettings(context.db, context.userId))
    byExercise.set(list.exercise_id, list.settings);

  return byExercise;
}

function profileTools(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_profile",
    title: "Profile",
    description: "Display name, height cm, weekly strength target, and latest weigh-in.",
    annotations: READ_ONLY,
    input: noInput,
    run: async () => {
      const profile = await findProfile(context.db, context.userId);

      if (profile === undefined) return toolError("not_found", "No profile.");

      return toolResult("Profile of " + profile.display_name + ".", { ...profile });
    },
  });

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

      const needle = input.query?.toLowerCase();
      const exercises = [];

      for (const row of rows) {
        if (exercises.length === input.limit) break;

        if (named(row, needle)) exercises.push(catalogEntry(row));
      }

      return toolResult(plural(exercises.length, "exercise", "exercises") + " found.", {
        exercises,
      });
    },
  });
}

function sessionTools(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "list_sessions",
    title: "List training sessions",
    description:
      "The user's logged sessions, newest first, as summaries. detail: true adds exercises and " +
      "sets. Page with before=<oldest performed_on seen> (YYYY-MM-DD, Europe/Berlin, exclusive); " +
      "type filters strength, bike, or swim. owner reads a shared training log.",
    annotations: READ_ONLY,
    input: sessionListQuerySchema.omit({ include: true }).extend({
      owner: ownerInput,
      detail: z.boolean().default(false).describe("Include exercises and sets"),
    }),
    run: async (input) => {
      const owner = await dataOwner(context, input.owner, "training");

      if (!owner.ok) return owner.refusal;

      // An agent reads JSON, not a fixed decoder, so it always gets swims (ADR-017).
      const filter = { ...input, include: "swim" } as const;
      const sessions = await listSessions(context.db, owner.userId, filter, context.locale);
      const oldest = sessions.at(-1)?.performed_on;
      const tail = oldest === undefined ? "." : ", oldest " + oldest + ".";

      const rows = input.detail
        ? sessions.map((session: SessionView) => sessionDetail(session))
        : sessions.map((session: SessionView) => sessionSummary(session));

      return toolResult(plural(sessions.length, "session", "sessions") + tail, { sessions: rows });
    },
  });
}

function getSessionTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_session",
    title: "Get a training session",
    description:
      "One logged session by id, with exercises and sets (work sets only, warm-ups under " +
      "warmup_sets; weight_kg kg, duration_s seconds). Own sessions also carry each exercise's " +
      "machine settings. With owner, a session of a user who shares their training log.",
    annotations: READ_ONLY,
    input: z.strictObject({ id: z.string().min(1).max(80), owner: ownerInput }),
    run: async (input) => {
      const owner = await dataOwner(context, input.owner, "training");

      if (!owner.ok) return owner.refusal;

      const session = await findSession(context.db, input.id, owner.userId, context.locale);

      if (session === undefined) return toolError("not_found", "No such session.");

      const summary = session.type + " session on " + session.performed_on + ".";

      // A share covers the training log, not how the owner sets up a machine.
      if (session.type !== "strength" || owner.userId !== context.userId)
        return toolResult(summary, sessionDetail(session));

      const byExercise = await settingsByExercise(context);

      return toolResult(summary, sessionDetail(session, byExercise));
    },
  });
}

export const readTools: readonly ToolRegistration[] = [profileTools, sessionTools, getSessionTool];
