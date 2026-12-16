import type { ExerciseEquipment, ExerciseMeasure } from "../exercise-types";
import type { ExerciseSetting, Session } from "../types";

/**
 * The MCP read views of a session. The REST API keeps the full row; an agent pays
 * for every field in its context, so these carry what a decision needs and leave
 * the rest for get_session with detail.
 */

type ViewSet = {
  readonly set_number: number;
  readonly reps: number;
  readonly weight_kg: number;
  readonly duration_s: number | null;
  readonly distance_m: number | null;
  readonly level: number | null;
};

type ViewExercise = {
  readonly exercise_id: string;
  readonly exercise_display_name: string;
  readonly exercise_measure: ExerciseMeasure;
  readonly exercise_equipment: ExerciseEquipment | null;
  readonly notes: string | null;
  readonly superset: number | null;
  readonly warmup_sets: readonly ViewSet[];
  readonly sets: readonly ViewSet[];
};

type ViewSessionBase = {
  readonly id: string;
  readonly performed_on: string;
  readonly notes: string | null;
};

type StrengthView = ViewSessionBase & {
  readonly type: "strength";
  readonly exercises: readonly ViewExercise[];
};

type BikeView = ViewSessionBase & {
  readonly type: "bike";
  readonly duration_min: number;
  readonly distance_km: number | null;
  readonly kcal: number | null;
};

type SwimView = ViewSessionBase & {
  readonly type: "swim";
  readonly duration_min: number;
  readonly distance_m: number | null;
  readonly pool_length_m: number | null;
  readonly kcal: number | null;
};

/** A Session, deeply readonly; every Session fits. */
export type SessionView = StrengthView | BikeView | SwimView;

/** The machine settings of one exercise, looked up by id. */
export interface SettingsLookup {
  readonly get: (exerciseId: string) => readonly Readonly<ExerciseSetting>[] | undefined;
}

export type CompactSet = {
  set_number: number;
  reps: number;
  weight_kg: number;
  duration_s?: number;
  distance_m?: number;
  level?: number;
};

export type CompactExercise = {
  exercise_id: string;
  exercise_display_name: string;
  exercise_measure: ExerciseMeasure;
  exercise_equipment?: ExerciseEquipment;
  notes?: string;
  superset?: number;
  settings?: readonly ExerciseSetting[];
  warmup_sets: CompactSet[];
  sets: CompactSet[];
};

export type SessionSummary = {
  id: string;
  type: Session["type"];
  performed_on: string;
  notes?: string;
  exercise_count?: number;
  set_count?: number;
  duration_min?: number;
  distance_km?: number;
  distance_m?: number;
  pool_length_m?: number;
  kcal?: number;
};

export type CompactStrengthSession = {
  id: string;
  type: "strength";
  performed_on: string;
  notes?: string;
  exercises: CompactExercise[];
};

export type CompactCardioSession = {
  id: string;
  type: "bike" | "swim";
  performed_on: string;
  notes?: string;
  duration_min: number;
  distance_km?: number;
  distance_m?: number;
  pool_length_m?: number;
  kcal?: number;
};

export type CompactSession = CompactStrengthSession | CompactCardioSession;

function present<T>(value: T | null | undefined): value is T {
  return value !== null && value !== undefined;
}

export function compactSet(set: ViewSet): CompactSet {
  const out: CompactSet = {
    set_number: set.set_number,
    reps: set.reps,
    weight_kg: set.weight_kg,
  };

  if (present(set.duration_s)) out.duration_s = set.duration_s;

  if (present(set.distance_m)) out.distance_m = set.distance_m;

  if (present(set.level)) out.level = set.level;

  return out;
}

function compactExercise(
  entry: ViewExercise,
  settings: readonly Readonly<ExerciseSetting>[] | undefined,
): CompactExercise {
  const out: CompactExercise = {
    exercise_id: entry.exercise_id,
    exercise_display_name: entry.exercise_display_name,
    exercise_measure: entry.exercise_measure,
    warmup_sets: entry.warmup_sets.map((set) => compactSet(set)),
    sets: entry.sets.map((set) => compactSet(set)),
  };

  if (present(entry.exercise_equipment)) out.exercise_equipment = entry.exercise_equipment;

  if (present(entry.notes)) out.notes = entry.notes;

  if (present(entry.superset)) out.superset = entry.superset;

  if (settings !== undefined) out.settings = settings;

  return out;
}

function strengthDetail(session: StrengthView, lookup: SettingsLookup | undefined) {
  const out: CompactStrengthSession = {
    id: session.id,
    type: "strength",
    performed_on: session.performed_on,
    exercises: session.exercises.map((entry) =>
      compactExercise(entry, lookup?.get(entry.exercise_id)),
    ),
  };

  if (present(session.notes)) out.notes = session.notes;

  return out;
}

function swimDetail(session: SwimView): CompactCardioSession {
  const out: CompactCardioSession = {
    id: session.id,
    type: "swim",
    performed_on: session.performed_on,
    duration_min: session.duration_min,
  };

  if (present(session.notes)) out.notes = session.notes;

  if (present(session.distance_m)) out.distance_m = session.distance_m;

  if (present(session.pool_length_m)) out.pool_length_m = session.pool_length_m;

  if (present(session.kcal)) out.kcal = session.kcal;

  return out;
}

function bikeDetail(session: BikeView): CompactCardioSession {
  const out: CompactCardioSession = {
    id: session.id,
    type: "bike",
    performed_on: session.performed_on,
    duration_min: session.duration_min,
  };

  if (present(session.notes)) out.notes = session.notes;

  if (present(session.distance_km)) out.distance_km = session.distance_km;

  if (present(session.kcal)) out.kcal = session.kcal;

  return out;
}

export function sessionDetail(session: SessionView, lookup?: SettingsLookup): CompactSession {
  if (session.type === "strength") return strengthDetail(session, lookup);

  if (session.type === "swim") return swimDetail(session);

  return bikeDetail(session);
}

function strengthSummary(session: StrengthView): SessionSummary {
  let sets = 0;

  for (const entry of session.exercises) sets += entry.sets.length;

  const out: SessionSummary = {
    id: session.id,
    type: "strength",
    performed_on: session.performed_on,
    exercise_count: session.exercises.length,
    set_count: sets,
  };

  if (present(session.notes)) out.notes = session.notes;

  return out;
}

function swimSummary(session: SwimView): SessionSummary {
  const out: SessionSummary = {
    id: session.id,
    type: "swim",
    performed_on: session.performed_on,
    duration_min: session.duration_min,
  };

  if (present(session.notes)) out.notes = session.notes;

  if (present(session.distance_m)) out.distance_m = session.distance_m;

  if (present(session.pool_length_m)) out.pool_length_m = session.pool_length_m;

  if (present(session.kcal)) out.kcal = session.kcal;

  return out;
}

function bikeSummary(session: BikeView): SessionSummary {
  const out: SessionSummary = {
    id: session.id,
    type: "bike",
    performed_on: session.performed_on,
    duration_min: session.duration_min,
  };

  if (present(session.notes)) out.notes = session.notes;

  if (present(session.distance_km)) out.distance_km = session.distance_km;

  if (present(session.kcal)) out.kcal = session.kcal;

  return out;
}

export function sessionSummary(session: SessionView): SessionSummary {
  if (session.type === "strength") return strengthSummary(session);

  if (session.type === "swim") return swimSummary(session);

  return bikeSummary(session);
}
