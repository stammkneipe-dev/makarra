import type { WorkoutCategory } from "./domain/workout-catalog";
import type { ExerciseEquipment } from "./exercise-types";
import type { AccountExport, DateString, Weekday } from "./types";

/** Kept in their own file so src/types.ts stays under 300 lines (ADR Trainingspläne). */
export type ProgressionRule =
  | { kind: "none" }
  | { kind: "linear"; increment_kg: number; deload_after: number; deload_percent: number }
  | {
      kind: "double";
      rep_min: number;
      rep_max: number;
      increment_kg: number;
      deload_after: number;
      deload_percent: number;
    };

/** A warm-up target (ADR-009). Plans copy it unchanged; no progression rule reads it. */
export type ProgramWarmupSet = { reps: number; weight_kg: number | null; rest_seconds: number };

export type ProgramExperience = "beginner" | "intermediate";

/** home is bodyweight only (ADR-037); old apps skip programs with a value they do not know. */
export type ProgramEquipment = "gym" | "dumbbells" | "home";

export type ProgramExercise = {
  id: string;
  exercise_id: string;
  exercise_name: string;
  exercise_name_de: string | null;
  /** The name in the request's language (Accept-Language, ADR-019); falls back like display_name. */
  exercise_display_name: string;
  /** Equipment of the exercise (ADR-037); null when the catalog does not know it. */
  exercise_equipment: ExerciseEquipment | null;
  position: number;
  sets: number;
  reps: number;
  rest_seconds: number;
  duration_s: number | null;
  distance_m: number | null;
  level: number | null;
  main: boolean;
  progression: ProgressionRule;
  warmup_sets: ProgramWarmupSet[];
  suggested_weight_kg?: number | null;
  notes: string | null;
  /** Same number on adjacent entries of the workout: one superset (ADR-012). */
  superset: number | null;
};

/** title is German for built-in programs; display_title is in the request's language (ADR-019). */
export type ProgramWorkout = {
  id: string;
  position: number;
  title: string;
  display_title: string;
  /** Rough length of one session (ADR-037). */
  estimated_minutes: number;
  exercises: ProgramExercise[];
};

export type Program = {
  id: string;
  builtin: boolean;
  client_request_id: string | null;
  title: string;
  description: string | null;
  experience: ProgramExperience;
  equipment: ProgramEquipment;
  sessions_per_week: number;
  weeks: number;
  deload_week: number | null;
  deload_load_percent: number;
  /** title and description in the request's language; German and own texts are stored as is. */
  display_title: string;
  display_description: string | null;
  next_program_id: string | null;
  /** [equipment]: the section the apps show it in (ADR-037). */
  categories: WorkoutCategory[];
  /** Equipment its exercises need beyond bodyweight, canonical order (ADR-037). */
  requires: ExerciseEquipment[];
  workouts: ProgramWorkout[];
  created_at: string;
  updated_at: string;
};

export type ProgramRunStatus = "active" | "completed" | "ended";

/** Targets of one exercise in a run. weight_kg is per dumbbell for dumbbell exercises. */
export type ProgramRunExercise = {
  exercise_id: string;
  exercise_name: string;
  exercise_name_de: string | null;
  /** The name in the request's language (Accept-Language, ADR-019); falls back like display_name. */
  exercise_display_name: string;
  sets: number;
  reps: number;
  rest_seconds: number;
  duration_s: number | null;
  distance_m: number | null;
  level: number | null;
  main: boolean;
  progression: ProgressionRule;
  warmup_sets: ProgramWarmupSet[];
  start_weight_kg: number | null;
  weight_kg: number | null;
  last_lifted_kg: number | null;
  fail_streak: number;
};

export type NextProgramWorkout = {
  number: number;
  week: number;
  workout_title: string;
  deload: boolean;
  /** The open plan that carries this number, if one exists today or later. */
  plan_id: string | null;
  planned_on: DateString | null;
};

export type ProgramLiftResult = {
  exercise_id: string;
  exercise_name: string;
  exercise_name_de: string | null;
  /** The name in the request's language (Accept-Language, ADR-019); falls back like display_name. */
  exercise_display_name: string;
  start_weight_kg: number | null;
  last_lifted_kg: number | null;
  gained_kg: number | null;
};

export type ProgramSummary = {
  sessions_done: number;
  volume_kg: number;
  lifts: ProgramLiftResult[];
};

/** supersets[i] is the superset number of exercise_ids[i] (ADR-012); null outside a group. */
export type RunWorkout = { title: string; exercise_ids: string[]; supersets: (number | null)[] };

export type ProgramRun = {
  id: string;
  client_request_id: string | null;
  program_id: string | null;
  title: string;
  status: ProgramRunStatus;
  weekdays: readonly Weekday[];
  progressive: boolean;
  sessions_per_week: number;
  weeks: number;
  deload_week: number | null;
  sessions_done: number;
  sessions_total: number;
  started_on: DateString;
  finished_on: DateString | null;
  next: NextProgramWorkout | null;
  workouts: RunWorkout[];
  exercises: ProgramRunExercise[];
  summary: ProgramSummary | null;
  created_at: string;
  updated_at: string;
};

/** AccountExport plus the user's own programs (built-in ones are not exported) and runs. */
export type ProgramAccountExport = AccountExport & {
  programs: Program[];
  program_runs: ProgramRun[];
};
