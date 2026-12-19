// Equipment needs, categories and duration of built-in programs and ready workouts (ADR-037).

import type { ExerciseEquipment } from "../exercise-types";
import { canonicalEquipment } from "./gyms";

/** Section and filter ids the apps know; the first one of an item is its section. Apps own the labels. */
export const WORKOUT_CATEGORIES = [
  "gym",
  "dumbbells",
  "home",
  "full_body",
  "upper_body",
  "lower_body",
  "core",
  "mobility",
] as const;

export type WorkoutCategory = (typeof WORKOUT_CATEGORIES)[number];

/**
 * What an item needs beyond the body: the equipment of its exercises without bodyweight, in
 * canonical order. An exercise without known equipment counts as other, so a filter for "no
 * equipment" never shows something it cannot vouch for.
 */
export function requiredEquipment(
  equipment: readonly (ExerciseEquipment | null)[],
): ExerciseEquipment[] {
  const needed: ExerciseEquipment[] = [];

  for (const item of equipment) if (item !== "bodyweight") needed.push(item ?? "other");

  return canonicalEquipment(needed);
}

/** Whether every required item is available; bodyweight is always there. */
export function fitsEquipment(
  requires: readonly ExerciseEquipment[],
  available: readonly ExerciseEquipment[],
): boolean {
  return requires.every((item) => available.includes(item));
}

/** The items that fit ?available=; without the parameter every item. */
export function fittingItems<T extends { readonly requires: readonly ExerciseEquipment[] }>(
  items: readonly T[],
  available: readonly ExerciseEquipment[] | undefined,
): T[] {
  const kept: T[] = [];

  for (const item of items)
    if (available === undefined || fitsEquipment(item.requires, available)) kept.push(item);

  return kept;
}

export type TimedEntry = {
  readonly sets: number;
  readonly reps: number;
  readonly rest_seconds: number;
  readonly duration_s: number | null;
};

const SECONDS_PER_REP = 3;
const CHANGE_SECONDS = 30;

/**
 * A rough duration for lists and filters: per set the work (duration_s, else 3 s a rep) and the
 * rest, plus 30 s to change exercise, rounded to 5 minutes and at least 5.
 */
export function estimatedMinutes(entries: readonly TimedEntry[]): number {
  let seconds = 0;

  for (const entry of entries) {
    const work = entry.duration_s ?? entry.reps * SECONDS_PER_REP;

    seconds += entry.sets * (work + entry.rest_seconds) + CHANGE_SECONDS;
  }

  return Math.max(5, Math.round(seconds / 300) * 5);
}

type EquippedWorkout = {
  readonly exercises: readonly { readonly exercise_equipment: ExerciseEquipment | null }[];
};

/** requiredEquipment over every exercise of every workout of a program. */
export function programRequires(workouts: readonly EquippedWorkout[]): ExerciseEquipment[] {
  const needs: (ExerciseEquipment | null)[] = [];

  for (const workout of workouts)
    for (const exercise of workout.exercises) needs.push(exercise.exercise_equipment);

  return requiredEquipment(needs);
}
