import type { ExerciseKind, MuscleGroup } from "../exercise-types";
import type { ExerciseMuscle, Muscle, MuscleRole } from "../muscle-types";
import { fallbackMuscle, isMuscle } from "./muscles";

export const MUSCLE_GROUPS = [
  "chest",
  "back",
  "shoulders",
  "arms",
  "core",
  "legs",
  "cardio",
] as const satisfies readonly MuscleGroup[];

export const EXERCISE_EQUIPMENT = [
  "barbell",
  "dumbbell",
  "kettlebell",
  "cable",
  "machine",
  "bodyweight",
  "band",
  "other",
] as const;

const MUSCLE_GROUP_OF: Readonly<Record<Muscle, Exclude<MuscleGroup, "cardio">>> = {
  chest: "chest",
  back: "back",
  shoulders: "shoulders",
  biceps: "arms",
  triceps: "arms",
  forearms: "arms",
  quads: "legs",
  hamstrings: "legs",
  glutes: "legs",
  calves: "legs",
  abs: "core",
};

const MAX_SECONDARY = 3;

/** The coarse group a muscle sits in: biceps, triceps, forearms are arms; quads, hamstrings, glutes, calves are legs; abs is core. */
export function groupOfMuscle(muscle: Muscle): Exclude<MuscleGroup, "cardio"> {
  return MUSCLE_GROUP_OF[muscle];
}

export type MuscleChoice = Readonly<{
  /** As sent; ids are checked here with isMuscle. */
  muscles?: readonly Readonly<{ muscle: string; role: MuscleRole }>[] | undefined;
  muscle_group?: MuscleGroup | undefined;
}>;

export type MuscleIssue = Readonly<{ path: string; message: string }>;

export type ResolvedMuscles =
  | {
      readonly ok: true;
      readonly muscle_group: MuscleGroup;
      readonly muscles: readonly ExerciseMuscle[];
    }
  | { readonly ok: false; readonly issue: MuscleIssue };

function refuse(path: string, message: string): ResolvedMuscles {
  return { ok: false, issue: { path, message } };
}

function parseMuscles(sent: NonNullable<MuscleChoice["muscles"]>): ExerciseMuscle[] | MuscleIssue {
  const parsed: ExerciseMuscle[] = [];

  for (const [index, entry] of sent.entries()) {
    const { muscle } = entry;

    if (!isMuscle(muscle)) return { path: `muscles.${index}.muscle`, message: "Unknown muscle." };

    if (parsed.some((known) => known.muscle === muscle))
      return { path: `muscles.${index}.muscle`, message: "Muscle listed twice." };

    parsed.push({ muscle, role: entry.role });
  }

  return parsed;
}

function resolveStrengthMuscles(
  sent: NonNullable<MuscleChoice["muscles"]>,
  muscleGroup: MuscleGroup | undefined,
): ResolvedMuscles {
  const muscles = parseMuscles(sent);

  if (!Array.isArray(muscles)) return { ok: false, issue: muscles };

  const primary = muscles.filter((entry) => entry.role === "primary");

  if (primary.length !== 1) return refuse("muscles", "Exactly one primary muscle.");

  if (muscles.length - 1 > MAX_SECONDARY)
    return refuse("muscles", "At most three secondary muscles.");

  const [first] = primary;

  if (first === undefined) return refuse("muscles", "Exactly one primary muscle.");

  const group = groupOfMuscle(first.muscle);

  if (muscleGroup !== undefined && muscleGroup !== group)
    return refuse("muscle_group", `The primary muscle belongs to ${group}.`);

  return { ok: true, muscle_group: group, muscles };
}

/** Muscles and the coarse group of a new or changed own exercise; the group follows the primary muscle. */
export function resolveMuscles(kind: ExerciseKind, choice: MuscleChoice): ResolvedMuscles {
  const sent = choice.muscles;

  if (kind !== "strength") {
    if (sent !== undefined && sent.length > 0)
      return refuse("muscles", "Only strength exercises have muscles.");

    if (choice.muscle_group !== undefined && choice.muscle_group !== "cardio")
      return refuse("muscle_group", "Cardio exercises use cardio.");

    return { ok: true, muscle_group: "cardio", muscles: [] };
  }

  if (sent !== undefined) return resolveStrengthMuscles(sent, choice.muscle_group);

  const group = choice.muscle_group;

  if (group === undefined) return refuse("muscles", "A strength exercise needs a primary muscle.");

  if (group === "cardio") return refuse("muscle_group", "Strength exercises need a body group.");

  const fallback = fallbackMuscle(group);

  return {
    ok: true,
    muscle_group: group,
    muscles: fallback === undefined ? [] : [{ muscle: fallback, role: "primary" }],
  };
}

const UMLAUTS: readonly (readonly [RegExp, string])[] = [
  [/ß/gu, "ss"],
  [/ä/gu, "ae"],
  [/ö/gu, "oe"],
  [/ü/gu, "ue"],
];

/** Lowercase, ß to ss, ä to ae, ö to oe, ü to ue, accents and punctuation gone, single spaces. */
export function nameKey(name: string): string {
  let key = name.toLowerCase();

  for (const [pattern, replacement] of UMLAUTS) key = key.replace(pattern, replacement);

  return key
    .normalize("NFD")
    .replaceAll(/\p{M}/gu, "")
    .replaceAll(/[^\p{L}\p{N}]+/gu, " ")
    .trim();
}

export type ExerciseName = Readonly<{
  id: string;
  user_id: string | null;
  name: string;
  name_de: string | null;
}>;

export type Duplicate = Readonly<{ reason: "catalog_name" | "own_name"; id: string }>;

function sameName(row: ExerciseName, key: string): boolean {
  return nameKey(row.name) === key || (row.name_de !== null && nameKey(row.name_de) === key);
}

/** names holds the catalog and the user's own rows only, archived included; selfId skips the renamed row. */
export function duplicateOf(
  name: string,
  names: readonly ExerciseName[],
  selfId?: string,
): Duplicate | undefined {
  const key = nameKey(name);
  const catalog = names.find((row) => row.user_id === null && sameName(row, key));

  if (catalog !== undefined) return { reason: "catalog_name", id: catalog.id };

  const own = names.find((row) => row.user_id !== null && row.id !== selfId && sameName(row, key));

  return own === undefined ? undefined : { reason: "own_name", id: own.id };
}

/** true keeps an earlier timestamp, false clears it, undefined leaves it. */
export function archivedAt(
  current: string | null,
  archived: boolean | undefined,
  nowIso: string,
): string | null {
  if (archived === undefined) return current;

  if (!archived) return null;

  return current ?? nowIso;
}
