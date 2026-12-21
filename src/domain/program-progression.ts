import type { ProgramSummary, ProgramWarmupSet, ProgressionRule } from "../program-types";
import type { SetKind } from "../types";
import type { LastWeight } from "./routines";
import type { Interval, LoggedSet } from "./set-kind";
import { isWorkSet, WARMUP_REST_SECONDS } from "./warmups";

/** The targets of one exercise in a program, before a run adds its state. */
export type NormalizedExercise = Interval & {
  readonly exercise_id: string;
  readonly sets: number;
  readonly reps: number;
  readonly rest_seconds: number;
  readonly suggested_weight_kg?: number | null;
  readonly main: boolean;
  readonly progression: Readonly<ProgressionRule>;
  readonly warmup_sets: readonly Readonly<ProgramWarmupSet>[];
};

/** Targets plus progression state per exercise of a run. weight_kg is per dumbbell. */
export type RunExerciseState = NormalizedExercise & {
  readonly start_weight_kg: number | null;
  readonly weight_kg: number | null;
  readonly last_lifted_kg: number | null;
  readonly fail_streak: number;
};

export type NamedState = RunExerciseState & {
  readonly exercise_name: string;
  readonly exercise_name_de: string | null;
  readonly exercise_display_name: string;
};

export type Outcome = "met" | "missed" | "absent";

export type ProgressOptions = {
  readonly progressive: boolean;
  readonly deload: boolean;
  readonly heaviestKg: number | null;
};

const EPSILON = 0.001;

/** The smallest weight change a rule works in: its increment up to 2.5 kg, else 0.5 kg. */
export function loadStep(rule: Readonly<ProgressionRule>): number {
  if (rule.kind === "none" || rule.increment_kg <= 0) return 0.5;

  return Math.min(rule.increment_kg, 2.5);
}

/** Rounds down to a multiple of step, without float noise. */
export function roundDown(weightKg: number, step: number): number {
  return Math.round(Math.floor(weightKg / step + 1e-9) * step * 1000) / 1000;
}

function plus(weightKg: number, incrementKg: number): number {
  return Math.round((weightKg + incrementKg) * 1000) / 1000;
}

/** The sets that count toward a target: strength work sets. Warm-ups count for nothing (ADR-009). */
export function countedSets(sets: readonly LoggedSet[]): LoggedSet[] {
  const counted: LoggedSet[] = [];

  for (const set of sets) if (set.duration_s === null && isWorkSet(set)) counted.push(set);

  return counted;
}

/**
 * met: the first `sets` counted sets each reach the reps and the target weight. Without a work
 * set the exercise is absent: warm-ups alone neither meet nor miss.
 */
export function outcome(target: Readonly<RunExerciseState>, sets: readonly LoggedSet[]): Outcome {
  const counted = countedSets(sets);

  if (counted.length === 0) return "absent";

  if (counted.length < target.sets) return "missed";

  const first = counted.slice(0, target.sets);
  const goal = target.weight_kg;

  const met = first.every(
    (set) => set.reps >= target.reps && (goal === null || set.weight_kg >= goal - EPSILON),
  );

  return met ? "met" : "missed";
}

function lowestReps(target: Readonly<RunExerciseState>, sets: readonly LoggedSet[]): number {
  const reps = countedSets(sets)
    .slice(0, target.sets)
    .map((set) => set.reps);

  return reps.length === 0 ? 0 : Math.min(...reps);
}

function failed(state: Readonly<RunExerciseState>, repMin: number | null): RunExerciseState {
  const rule = state.progression;
  const streak = state.fail_streak + 1;

  if (rule.kind === "none" || streak < rule.deload_after) return { ...state, fail_streak: streak };

  const weight =
    state.weight_kg === null
      ? null
      : roundDown(state.weight_kg * (1 - rule.deload_percent / 100), loadStep(rule));

  return { ...state, weight_kg: weight, reps: repMin ?? state.reps, fail_streak: 0 };
}

function doubleMet(state: Readonly<RunExerciseState>, lowest: number): RunExerciseState {
  const rule = state.progression;

  if (rule.kind !== "double") return state;

  const weight = state.weight_kg ?? 0;

  if (lowest < rule.rep_max)
    return { ...state, reps: Math.min(rule.rep_max, lowest + 1), fail_streak: 0 };

  if (rule.increment_kg <= 0 || weight === 0)
    return { ...state, reps: rule.rep_max, fail_streak: 0 };

  return {
    ...state,
    weight_kg: plus(weight, rule.increment_kg),
    reps: rule.rep_min,
    fail_streak: 0,
  };
}

function ruled(
  state: Readonly<RunExerciseState>,
  result: Outcome,
  sets: readonly LoggedSet[],
): RunExerciseState {
  const rule = state.progression;

  if (rule.kind === "linear") {
    if (result === "missed") return failed(state, null);

    const weight = state.weight_kg ?? 0;

    return {
      ...state,
      weight_kg: weight === 0 ? 0 : plus(weight, rule.increment_kg),
      fail_streak: 0,
    };
  }

  if (rule.kind === "double")
    return result === "missed"
      ? failed(state, rule.rep_min)
      : doubleMet(state, lowestReps(state, sets));

  return state;
}

/** The state after one counted session; see the table in ADR Trainingspläne and issue #68 6.5. */
export function progressed(
  state: Readonly<RunExerciseState>,
  result: Outcome,
  options: Readonly<ProgressOptions>,
  sets: readonly LoggedSet[] = [],
): RunExerciseState {
  if (result === "absent" || state.duration_s !== null) return state;

  const lifted = { ...state, last_lifted_kg: options.heaviestKg ?? state.last_lifted_kg };

  if (state.weight_kg === null && options.heaviestKg !== null)
    return {
      ...lifted,
      weight_kg: options.heaviestKg,
      start_weight_kg: state.start_weight_kg ?? options.heaviestKg,
    };

  if (!options.progressive || options.deload || state.progression.kind === "none") return lifted;

  return ruled(lifted, result, sets);
}

/** weight × reps over every counted set of the session (ADR-007 "bewegt"). */
export function volumeKg(sets: readonly LoggedSet[]): number {
  let total = 0;

  for (const set of countedSets(sets)) total += set.weight_kg * set.reps;

  return Math.round(total * 1000) / 1000;
}

export function heaviest(sets: readonly LoggedSet[]): number | null {
  const weights = countedSets(sets).map((set) => set.weight_kg);

  return weights.length === 0 ? null : Math.max(...weights);
}

/** Start weight: explicit, else the last session's heaviest, else null. Double starts at rep_min. */
export function startState(
  exercises: readonly NormalizedExercise[],
  explicit: readonly { readonly exercise_id: string; readonly weight_kg: number | null }[],
  lastWeights: readonly LastWeight[],
): RunExerciseState[] {
  return exercises.map((exercise) => {
    const given = explicit.find((entry) => entry.exercise_id === exercise.exercise_id);
    const last = lastWeights.find((entry) => entry.exercise_id === exercise.exercise_id);

    const chosen =
      given === undefined
        ? (exercise.suggested_weight_kg ?? last?.weight_kg ?? null)
        : given.weight_kg;

    const weight = exercise.duration_s === null ? chosen : null;
    const rule = exercise.progression;

    return {
      ...exercise,
      reps: rule.kind === "double" ? rule.rep_min : exercise.reps,
      start_weight_kg: weight,
      weight_kg: weight,
      last_lifted_kg: null,
      fail_streak: 0,
    };
  });
}

export function programSummary(
  exercises: readonly NamedState[],
  sessions: readonly { readonly volume_kg: number }[],
): ProgramSummary {
  let volume = 0;

  for (const session of sessions) volume += session.volume_kg;

  const lifts = exercises.flatMap((exercise) => {
    if (!exercise.main) return [];

    const start = exercise.start_weight_kg;
    const last = exercise.last_lifted_kg;

    const gained =
      start === null || last === null ? null : Math.round((last - start) * 1000) / 1000;

    return [
      {
        exercise_id: exercise.exercise_id,
        exercise_name: exercise.exercise_name,
        exercise_name_de: exercise.exercise_name_de,
        exercise_display_name: exercise.exercise_display_name,
        start_weight_kg: start,
        last_lifted_kg: last,
        gained_kg: gained,
      },
    ];
  });

  return { sessions_done: sessions.length, volume_kg: Math.round(volume * 1000) / 1000, lifts };
}

/** The rule a template exercise gets: none for cardio and time, linear +5 kg for legs, else +2.5 kg. */
export function defaultRule(kind: SetKind, muscleGroup: string): ProgressionRule {
  if (kind !== "strength") return { kind: "none" };

  return {
    kind: "linear",
    increment_kg: muscleGroup === "legs" ? 5 : 2.5,
    deload_after: 3,
    deload_percent: 10,
  };
}

/** Warm-up targets as stored: 60 s rest when none is given (ADR-009). */
export function warmupTargets(
  sets: readonly Readonly<{
    reps: number;
    weight_kg?: number | null | undefined;
    rest_seconds?: number | undefined;
  }>[],
): ProgramWarmupSet[] {
  const targets: ProgramWarmupSet[] = [];

  for (const set of sets.slice(0, 10))
    targets.push({
      reps: set.reps,
      weight_kg: set.weight_kg ?? null,
      rest_seconds: set.rest_seconds ?? WARMUP_REST_SECONDS,
    });

  return targets;
}
