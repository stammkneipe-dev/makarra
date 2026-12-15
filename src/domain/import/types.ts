/** The apps whose CSV exports Makarra reads, one parser each (ADR-034). */
export const IMPORT_SOURCES = ["hevy", "strong", "fitnotes"] as const;

export type ImportSource = (typeof IMPORT_SOURCES)[number];

/** One set as the source file wrote it; the exercise kind decides what the plan keeps. */
export interface ImportedSet {
  readonly reps: number;
  readonly weightKg: number;
  readonly durationSeconds: number | null;
  readonly distanceM: number | null;
}

/** Sets of one exercise in one workout, warm-ups apart like a Makarra entry. */
export interface ImportedExercise {
  readonly name: string;
  readonly warmupSets: readonly ImportedSet[];
  readonly sets: readonly ImportedSet[];
}

/**
 * One workout of the file. sourceId is the source's identity for it (its start time and title, or
 * its date); the dedupe key hashes it, so parsing the same file twice yields the same keys.
 */
export interface ImportedWorkout {
  readonly sourceId: string;
  readonly performedOn: string;
  readonly title: string;
  readonly notes: string | null;
  readonly exercises: readonly ImportedExercise[];
}

export interface ParsedImport {
  readonly source: ImportSource;
  readonly workouts: readonly ImportedWorkout[];
  /** Data rows the parser could not use: no date, no exercise, or no set values. */
  readonly skippedRows: number;
}

export type ImportParseResult =
  | { readonly ok: true; readonly file: ParsedImport }
  | { readonly ok: false; readonly message: string };

export function setCount(exercise: Readonly<ImportedExercise>): number {
  return exercise.warmupSets.length + exercise.sets.length;
}

export function workoutSetCount(workout: Readonly<ImportedWorkout>): number {
  return workout.exercises.reduce((total, exercise) => total + setCount(exercise), 0);
}
