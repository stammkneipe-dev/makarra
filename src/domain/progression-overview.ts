import type { DateString, ExerciseProgress, LiftSummary, SetSnapshot } from "../types";
import { bestEstimate, repSets } from "./one-rep-max";
import { suggestProgression } from "./progression";

/** One set of a strength session inside the window, with its exercise and session. */
export type WindowSet = Readonly<SetSnapshot> & {
  readonly exercise_id: string;
  readonly exercise_name: string;
  readonly exercise_name_de: string | null;
  readonly exercise_display_name: string;
  readonly muscle_group: string;
  readonly created_at: string;
};

type SessionSets = {
  readonly id: string;
  readonly performed_on: DateString;
  readonly created_at: string;
  readonly sets: readonly WindowSet[];
};

// Same order as the latest-session lookup of GET /api/exercises/:id/progression.
function newerFirst(left: SessionSets, right: SessionSets): number {
  if (left.performed_on !== right.performed_on)
    return left.performed_on > right.performed_on ? -1 : 1;

  if (left.created_at !== right.created_at) return left.created_at > right.created_at ? -1 : 1;

  return left.id < right.id ? -1 : 1;
}

/** The heaviest set, more reps on a tie; a time set ranks by its hold first (issue #93). */
function heaviest(sets: readonly WindowSet[]): LiftSummary {
  let best: LiftSummary = { weight_kg: 0, reps: 0, duration_s: null };

  for (const set of sets) {
    const held = set.duration_s ?? 0;
    const bestHeld = best.duration_s ?? 0;
    const longer = held > bestHeld;
    const sameHold = held === bestHeld;
    const heavier = sameHold && set.weight_kg > best.weight_kg;
    const moreReps = sameHold && set.weight_kg === best.weight_kg && set.reps > best.reps;

    if (longer || heavier || moreReps)
      best = { weight_kg: set.weight_kg, reps: set.reps, duration_s: set.duration_s };
  }

  return best;
}

/** The rows grouped by a key, each group in input order. */
function groupBy(rows: readonly WindowSet[], key: (row: WindowSet) => string): WindowSet[][] {
  const groups = new Map<string, WindowSet[]>();

  for (const row of rows) {
    const group = groups.get(key(row)) ?? [];

    group.push(row);
    groups.set(key(row), group);
  }

  return [...groups.values()];
}

/** The sessions of one exercise's rows, newest first. */
function sessionsOf(rows: readonly WindowSet[]): SessionSets[] {
  const sessions: SessionSets[] = [];

  for (const sets of groupBy(rows, (row) => row.session_id)) {
    const first = sets.at(0);

    if (first !== undefined)
      sessions.push({
        id: first.session_id,
        performed_on: first.performed_on,
        created_at: first.created_at,
        sets,
      });
  }

  return sessions.toSorted(newerFirst);
}

function summarize(rows: readonly WindowSet[]): ExerciseProgress | undefined {
  const exercise = rows.at(0);
  const sessions = sessionsOf(rows);
  const latest = sessions.at(0);
  const earliest = sessions.at(-1);

  if (exercise === undefined || latest === undefined || earliest === undefined) return undefined;

  return {
    exercise_id: exercise.exercise_id,
    exercise_name: exercise.exercise_name,
    exercise_name_de: exercise.exercise_name_de,
    exercise_display_name: exercise.exercise_display_name,
    muscle_group: exercise.muscle_group,
    last_performed_on: latest.performed_on,
    last_best: heaviest(latest.sets),
    first_best_in_window: sessions.length > 1 ? heaviest(earliest.sets) : null,
    sessions_in_window: sessions.length,
    suggestion: suggestProgression(latest.sets),
    last_e1rm_kg: bestEstimate(repSets(latest.sets))?.e1rm_kg ?? null,
  };
}

type SortKey = Readonly<Pick<ExerciseProgress, "exercise_id" | "last_performed_on">>;

function newestExerciseFirst(left: SortKey, right: SortKey): number {
  if (left.last_performed_on !== right.last_performed_on)
    return left.last_performed_on > right.last_performed_on ? -1 : 1;

  return left.exercise_id < right.exercise_id ? -1 : 1;
}

/**
 * One summary per exercise in `rows`, most recently trained first; ties by exercise id.
 * `rows` are every set of the user's strength sessions inside the window.
 */
export function progressionOverview(rows: readonly WindowSet[]): ExerciseProgress[] {
  const summaries: ExerciseProgress[] = [];

  for (const exerciseRows of groupBy(rows, (row) => row.exercise_id)) {
    const summary = summarize(exerciseRows);

    if (summary !== undefined) summaries.push(summary);
  }

  return summaries.toSorted(newestExerciseFirst);
}
