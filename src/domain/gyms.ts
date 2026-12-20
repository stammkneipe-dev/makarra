import type { ExerciseEquipment } from "../exercise-types";
import type { EquipmentId } from "./equipment";
import { needsMet } from "./equipment";
import type { NeedsSource } from "./exercise-needs";
import { exerciseNeeds } from "./exercise-needs";
import { EXERCISE_NEEDS_OVERRIDES } from "./exercise-needs-overrides";
import { EXERCISE_EQUIPMENT } from "./own-exercise";

/** Canonical order of an equipment list: the enum order, as the API and D1 store it. */
export const EQUIPMENT_ORDER: readonly ExerciseEquipment[] = EXERCISE_EQUIPMENT;

/** Dedupes and sorts equipment into [EQUIPMENT_ORDER]. */
export function canonicalEquipment(values: readonly ExerciseEquipment[]): ExerciseEquipment[] {
  const present = new Set(values);

  return EQUIPMENT_ORDER.filter((value) => present.has(value));
}

/** What the active gym says about exercises (ADR-038); undefined fields mean "no preference". */
export type GymFilter = {
  /** undefined: no detailed list saved, so equipment hides nothing. */
  readonly available: readonly EquipmentId[] | undefined;
  readonly allow: readonly string[];
  readonly deny: readonly string[];
};

export const NO_GYM_FILTER: GymFilter = { available: undefined, allow: [], deny: [] };

/**
 * Whether the active gym can do an exercise: deny says no, allow says yes, otherwise its needs
 * must be met. An own exercise needs any id of its coarse equipment. An unmapped exercise passes,
 * because nobody can vouch for what it needs. Swaps rank by this.
 */
export function gymHas(exercise: Readonly<NeedsSource>, filter: Readonly<GymFilter>): boolean {
  if (filter.deny.includes(exercise.id)) return false;

  if (filter.allow.includes(exercise.id) || filter.available === undefined) return true;

  const needs = exerciseNeeds(exercise, EXERCISE_NEEDS_OVERRIDES);

  return needs.kind === "unmapped" || needsMet(needs.needs, filter.available);
}

/** Whether lists and pickers show an exercise: gymHas, except own exercises stay unless denied. */
export function gymShows(exercise: Readonly<NeedsSource>, filter: Readonly<GymFilter>): boolean {
  if (exercise.user_id !== null) return !filter.deny.includes(exercise.id);

  return gymHas(exercise, filter);
}

/** The exercises the active gym shows, in input order. */
export function gymVisible<T extends NeedsSource>(
  exercises: readonly T[],
  filter: Readonly<GymFilter>,
): T[] {
  return exercises.filter((exercise) => gymShows(exercise, filter));
}
