import type { SetKind } from "../../types";
import { loggedSet, setKindOf } from "../set-kind";
import type { LoggedSet, SetInput } from "../set-kind";
import { matchExercise, nameSuggestions } from "./catalog";
import type { CatalogEntry, CatalogIndex } from "./catalog";
import { setCount } from "./types";
import type { ImportedExercise, ImportedSet, ParsedImport } from "./types";

/** One exercise name of the file that no catalog name matched, with how many sets it holds. */
export interface UnmatchedExercise {
  readonly name: string;
  readonly sets: number;
  readonly suggestions: readonly string[];
}

export interface ImportSummary {
  readonly workouts: number;
  readonly sets: number;
  readonly matchedExercises: number;
  readonly unmatched: readonly UnmatchedExercise[];
  readonly skippedRows: number;
}

/** What the review step shows before anything is written. */
export function summarizeImport(
  file: Readonly<ParsedImport>,
  index: Readonly<CatalogIndex>,
): ImportSummary {
  let sets = 0;
  const matched = new Set<string>();
  const unmatched = new Map<string, number>();

  for (const workout of file.workouts) {
    for (const exercise of workout.exercises) {
      const count = setCount(exercise);
      sets += count;

      if (matchExercise(exercise.name, index) === undefined) {
        unmatched.set(exercise.name, (unmatched.get(exercise.name) ?? 0) + count);
      } else {
        matched.add(exercise.name);
      }
    }
  }

  return {
    workouts: file.workouts.length,
    sets,
    matchedExercises: matched.size,
    unmatched: [...unmatched.keys()]
      .toSorted(
        (left, right) =>
          (unmatched.get(right) ?? 0) - (unmatched.get(left) ?? 0) || left.localeCompare(right),
      )
      .map((name) => ({
        name,
        sets: unmatched.get(name) ?? 0,
        suggestions: nameSuggestions(name, index),
      })),
    skippedRows: file.skippedRows,
  };
}

export interface PlannedEntry {
  readonly exerciseId: string;
  readonly warmupSets: readonly LoggedSet[];
  readonly sets: readonly LoggedSet[];
}

export interface PlannedWorkout {
  readonly sourceId: string;
  readonly performedOn: string;
  readonly notes: string | null;
  readonly entries: readonly PlannedEntry[];
}

export interface PlanCounts {
  readonly workouts: number;
  readonly sets: number;
  /** Sets of an exercise the user skipped, of a bike exercise, or that the kind refused. */
  readonly skippedSets: number;
  readonly skippedNames: readonly string[];
}

export interface ImportPlan {
  readonly workouts: readonly PlannedWorkout[];
  readonly counts: PlanCounts;
}

export type PlanResult =
  | { readonly ok: true; readonly plan: ImportPlan }
  | { readonly ok: false; readonly unknown: readonly string[] };

/** The user's choice per unmatched source name: raw name to a catalog name; empty skips it. */
export type NameMapping = readonly (readonly [string, string])[];

interface Chooser {
  readonly choose: (raw: string) => CatalogEntry | undefined;
  readonly unknown: ReadonlySet<string>;
}

/** Resolves every raw name once: by its own name, else by the mapping, remembering misses. */
function chooserFor(index: Readonly<CatalogIndex>, mapping: NameMapping): Chooser {
  const resolved = new Map<string, CatalogEntry | undefined>();
  const unknown = new Set<string>();

  const choose = (raw: string): CatalogEntry | undefined => {
    if (resolved.has(raw)) return resolved.get(raw);

    const matched = matchExercise(raw, index);

    if (matched !== undefined) {
      resolved.set(raw, matched);

      return matched;
    }

    const typed = (mapping.find(([name]) => name === raw)?.[1] ?? "").trim();
    const chosen = typed === "" ? undefined : matchExercise(typed, index);

    if (typed !== "" && chosen === undefined) unknown.add(typed);

    resolved.set(raw, chosen);

    return chosen;
  };

  return { choose, unknown };
}

function inputOf(set: Readonly<ImportedSet>, kind: SetKind): SetInput {
  if (kind === "cardio")
    return { reps: 1, weight_kg: 0, duration_s: set.durationSeconds, distance_m: set.distanceM };

  if (kind === "time")
    return { reps: set.reps, weight_kg: set.weightKg, duration_s: set.durationSeconds };

  return { reps: set.reps, weight_kg: set.weightKg };
}

interface Converted {
  readonly warmupSets: readonly LoggedSet[];
  readonly sets: readonly LoggedSet[];
  readonly skipped: number;
}

function convertSets(
  entry: Readonly<CatalogEntry>,
  exercise: Readonly<ImportedExercise>,
): Converted {
  const warmupSets: LoggedSet[] = [];
  const sets: LoggedSet[] = [];
  let skipped = 0;
  const kind = setKindOf(entry) ?? "strength";

  for (const warmup of [true, false] as const) {
    for (const set of warmup ? exercise.warmupSets : exercise.sets) {
      // A cardio set is never a warm-up, and a 0-rep strength row is an empty set in the export.
      if (kind === "strength" && set.reps <= 0) {
        skipped += 1;
        continue;
      }

      const isWarmup = warmup && kind !== "cardio";
      const checked = loggedSet(kind, inputOf(set, kind), isWarmup);

      if (!checked.ok) {
        skipped += 1;
        continue;
      }

      if (isWarmup) warmupSets.push(checked.value);
      else sets.push(checked.value);
    }
  }

  return { warmupSets, sets, skipped };
}

interface EntryOutcome {
  readonly entry: PlannedEntry | undefined;
  readonly sets: number;
  readonly skippedSets: number;
  readonly skippedName: string | undefined;
}

function plannedEntryOf(
  exercise: Readonly<ImportedExercise>,
  choose: (raw: string) => CatalogEntry | undefined,
): EntryOutcome {
  const catalogEntry = choose(exercise.name);

  if (catalogEntry === undefined || catalogEntry.kind === "bike")
    return {
      entry: undefined,
      sets: 0,
      skippedSets: setCount(exercise),
      skippedName: exercise.name,
    };

  const converted = convertSets(catalogEntry, exercise);
  const total = converted.warmupSets.length + converted.sets.length;

  return {
    entry:
      total === 0
        ? undefined
        : {
            exerciseId: catalogEntry.id,
            warmupSets: converted.warmupSets,
            sets: converted.sets,
          },
    sets: total,
    skippedSets: converted.skipped,
    skippedName: undefined,
  };
}

interface Totals {
  readonly workouts: readonly PlannedWorkout[];
  readonly sets: number;
  readonly skippedSets: number;
  readonly skippedNames: readonly string[];
}

function planWorkouts(
  file: Readonly<ParsedImport>,
  choose: (raw: string) => CatalogEntry | undefined,
): Totals {
  const workouts: PlannedWorkout[] = [];
  const skippedNames = new Set<string>();
  let sets = 0;
  let skippedSets = 0;

  for (const workout of file.workouts) {
    const entries: PlannedEntry[] = [];

    for (const exercise of workout.exercises) {
      const outcome = plannedEntryOf(exercise, choose);

      sets += outcome.sets;
      skippedSets += outcome.skippedSets;

      if (outcome.skippedName !== undefined) skippedNames.add(outcome.skippedName);

      if (outcome.entry !== undefined) entries.push(outcome.entry);
    }

    if (entries.length > 0)
      workouts.push({
        sourceId: workout.sourceId,
        performedOn: workout.performedOn,
        notes: workout.notes,
        entries,
      });
  }

  return {
    workouts,
    sets,
    skippedSets,
    skippedNames: [...skippedNames].toSorted((left, right) => left.localeCompare(right)),
  };
}

/**
 * Turns the file into sessions to insert. A source exercise maps by its own name, or else by the
 * user's choice in mapping (raw name to a catalog name); an empty choice skips it. Unknown chosen
 * names come back so the review page can ask again.
 */
export function planImport(
  file: Readonly<ParsedImport>,
  index: Readonly<CatalogIndex>,
  mapping: NameMapping,
): PlanResult {
  const { choose, unknown } = chooserFor(index, mapping);
  const totals = planWorkouts(file, choose);

  if (unknown.size > 0)
    return {
      ok: false,
      unknown: [...unknown].toSorted((left, right) => left.localeCompare(right)),
    };

  return {
    ok: true,
    plan: {
      workouts: totals.workouts,
      counts: {
        workouts: totals.workouts.length,
        sets: totals.sets,
        skippedSets: totals.skippedSets,
        skippedNames: totals.skippedNames,
      },
    },
  };
}
