import { z } from "zod";
import { findProfile } from "../db/account";
import { allExerciseSettings } from "../db/exercise-settings";
import { listExercises } from "../db/exercises";
import { findSession, listSessions } from "../db/sessions";
import { sessionListQuerySchema } from "../schemas";
import type { Exercise, ExerciseSetting } from "../types";
import { dataOwner, ownerInput } from "./owner";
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

type SearchInput = z.infer<typeof searchInput>;

function matches(exercise: Readonly<Exercise>, input: Readonly<SearchInput>): boolean {
  const needle = input.query?.toLowerCase();

  const named =
    needle === undefined ||
    exercise.name.toLowerCase().includes(needle) ||
    (exercise.name_de?.toLowerCase().includes(needle) ?? false);

  return (
    named &&
    (input.muscle_group === undefined || exercise.muscle_group === input.muscle_group) &&
    (input.kind === undefined || exercise.kind === input.kind)
  );
}

/** The catalog row without instructions, which would flood the agent's context. */
function catalogEntry(exercise: Readonly<Exercise>) {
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
    description:
      "The user's display name, height in cm, weekly strength-session target, and latest " +
      "bodyweight (kg, date YYYY-MM-DD).",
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
      "Finds exercises in the global catalog and the user's own, own first, archived ones left " +
      "out. Use the returned id in other " +
      "tools. kind strength has reps and weight_kg, or with measure time (plank) duration_s in " +
      "seconds held and an optional weight_kg; cardio has duration_s; bike is its own session.",
    annotations: READ_ONLY,
    input: searchInput,
    run: async (input) => {
      const all = await listExercises(context.db, context.userId, "active");

      // Own exercises first: a user who created one usually means it.
      const exercises = all
        .toSorted(
          (a: Readonly<Exercise>, b: Readonly<Exercise>) =>
            Number(b.user_id !== null) - Number(a.user_id !== null),
        )
        .filter((exercise: Readonly<Exercise>) => matches(exercise, input))
        .slice(0, input.limit)
        .map((exercise: Readonly<Exercise>) => catalogEntry(exercise));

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
      "The user's logged sessions, newest performed_on first, with exercises and sets " +
      "(weight_kg in kg, duration_s in seconds). Page with before=<oldest performed_on seen>, " +
      "a date YYYY-MM-DD (Europe/Berlin), exclusive. type strength, bike, or swim filters; swim " +
      "has duration_min, distance_m in meters, and pool_length_m (null in open water). With " +
      "owner, the sessions of a user who shares their training log.",
    annotations: READ_ONLY,
    input: sessionListQuerySchema.omit({ include: true }).extend({ owner: ownerInput }),
    run: async (input) => {
      const owner = await dataOwner(context, input.owner, "training");

      if (!owner.ok) return owner.refusal;

      // An agent reads JSON, not a fixed decoder, so it always gets swims (ADR-017).
      const filter = { ...input, include: "swim" } as const;
      const sessions = await listSessions(context.db, owner.userId, filter);
      const oldest = sessions.at(-1)?.performed_on;
      const tail = oldest === undefined ? "." : ", oldest " + oldest + ".";

      return toolResult(plural(sessions.length, "session", "sessions") + tail, { sessions });
    },
  });
}

function getSessionTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "get_session",
    title: "Get a training session",
    description:
      "One logged session by id, with exercises and sets. Own sessions also carry each exercise's " +
      "machine settings. With owner, a session of a user who shares their training log.",
    annotations: READ_ONLY,
    input: z.strictObject({ id: z.string().min(1).max(80), owner: ownerInput }),
    run: async (input) => {
      const owner = await dataOwner(context, input.owner, "training");

      if (!owner.ok) return owner.refusal;

      const session = await findSession(context.db, input.id, owner.userId);

      if (session === undefined) return toolError("not_found", "No such session.");

      const summary = session.type + " session on " + session.performed_on + ".";

      // A share covers the training log, not how the owner sets up a machine.
      if (session.type !== "strength" || owner.userId !== context.userId)
        return toolResult(summary, { ...session });

      const byExercise = await settingsByExercise(context);
      const exercises = [];

      for (const entry of session.exercises)
        exercises.push({ ...entry, settings: byExercise.get(entry.exercise_id) ?? [] });

      return toolResult(summary, { ...session, exercises });
    },
  });
}

export const readTools: readonly ToolRegistration[] = [profileTools, sessionTools, getSessionTool];
