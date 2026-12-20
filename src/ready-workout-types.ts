// Built-in single workouts to start directly (ADR-037).

import type { WorkoutCategory } from "./domain/workout-catalog";
import type { ExerciseEquipment, ExerciseMeasure } from "./exercise-types";

/** Uniform sets: duration_s is the hold of a time exercise, null on a rep exercise. */
export type ReadyWorkoutExercise = {
  id: string;
  exercise_id: string;
  exercise_name: string;
  exercise_name_de: string | null;
  exercise_display_name: string;
  exercise_measure: ExerciseMeasure;
  exercise_equipment: ExerciseEquipment | null;
  position: number;
  sets: number;
  reps: number;
  rest_seconds: number;
  duration_s: number | null;
};

/** title is German; display_* are in the request's language. The first category is the section. */
export type ReadyWorkout = {
  id: string;
  title: string;
  description: string | null;
  display_title: string;
  display_description: string | null;
  categories: WorkoutCategory[];
  requires: ExerciseEquipment[];
  estimated_minutes: number;
  exercises: ReadyWorkoutExercise[];
};
