// Exercise shapes (ADR-013); src/types.ts re-exports them.

import type { ExerciseMuscle } from "./muscle-types";

/** strength and cardio go into strength sessions and plans; bike is a session of its own (ADR-005). */
export type ExerciseKind = "strength" | "bike" | "cardio";

/**
 * How a strength exercise counts a set (ADR-016): reps, or the time held in duration_s. Entries of
 * sessions, plans, and templates carry it as exercise_measure.
 */
export type ExerciseMeasure = "reps" | "time";

/** What a set must carry: strength reps, a strength hold (time), or a cardio interval (ADR-005). */
export type SetKind = "strength" | "time" | "cardio";

/** The coarse muscle_group values of the catalog; ADR-011's finer Muscle lives in exercise.muscles. */
export type MuscleGroup = "chest" | "back" | "shoulders" | "arms" | "core" | "legs" | "cardio";

export type ExerciseEquipment =
  | "barbell"
  | "dumbbell"
  | "kettlebell"
  | "cable"
  | "machine"
  | "bodyweight"
  | "band"
  | "other";

export type Exercise = {
  id: string;
  user_id: string | null;
  name: string;
  muscle_group: string;
  kind: ExerciseKind;
  video_url: string | null;
  /** German catalog name; null for custom exercises. */
  name_de: string | null;
  instructions: readonly string[];
  instructions_de: readonly string[];
  /** How-to images at https://images.makarra.stammkneipe.dev/<id>/<n>.jpg for n below this. */
  image_count: number;
  created_at: string;
  /** Empty for custom, cardio and bike exercises (ADR-011). */
  muscles: readonly ExerciseMuscle[];
  /** Null when the snapshot has no usable equipment (ADR-013 addendum). */
  equipment: ExerciseEquipment | null;
  /**
   * Server-derived: true only for an explicit bodyweight strength exercise with no gear needs.
   * Null/unknown equipment, cardio/bike, and bodyweight exercises needing a bar or bench are false.
   * Additive and optional on the wire; old responses without it read as false.
   */
  equipment_free?: boolean;
  notes: string | null;
  /** Set: hidden from lists, still valid by id in sessions, plans, templates, and programs. */
  archived_at: string | null;
  /** time only on strength: a set holds duration_s with reps 1 and an optional weight. */
  measure: ExerciseMeasure;
};

/**
 * An exercise as the API returns it (ADR-019): the stored row plus its name and steps in the
 * language of the request. A missing translation falls back to English.
 */
export type LocalizedExercise = Exercise & {
  display_name: string;
  display_instructions: readonly string[];
};

/**
 * A list row without how-to steps (#127): GET /api/exercises?fields=summary and search_exercises.
 * The steps stay on GET /api/exercises/:id.
 */
export type ExerciseSummary = ExerciseListRow & { display_name: string };

/** An exercises row read without instructions and instructions_de. */
export type ExerciseListRow = Omit<Exercise, "instructions" | "instructions_de">;

/** A row of exercise_translations; instructions has one step per English step, or none. */
export type ExerciseTranslation = {
  exercise_id: string;
  name: string;
  instructions: readonly string[];
};

/** One machine setting the user remembers for an exercise, e.g. label "Sitz", value "4" (#94). */
export type ExerciseSetting = {
  label: string;
  value: string;
};

/** The user's settings for one catalog or own exercise, in display order; at most 5. */
export type ExerciseSettings = {
  exercise_id: string;
  settings: ExerciseSetting[];
  /** When the list was last replaced; null while it is empty. */
  updated_at: string | null;
};
