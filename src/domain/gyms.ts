import type { ExerciseEquipment } from "../exercise-types";
import { EXERCISE_EQUIPMENT } from "./own-exercise";

/** Canonical order of an equipment list: the enum order, as the API and D1 store it. */
export const EQUIPMENT_ORDER: readonly ExerciseEquipment[] = EXERCISE_EQUIPMENT;

/** Dedupes and sorts equipment into [EQUIPMENT_ORDER]. */
export function canonicalEquipment(values: readonly ExerciseEquipment[]): ExerciseEquipment[] {
  const present = new Set(values);

  return EQUIPMENT_ORDER.filter((value) => present.has(value));
}

/**
 * Whether an exercise can be done with [available] equipment (#291). No list means no active gym or
 * no equipment saved there, so nothing is filtered. An exercise with no known equipment, and a
 * bodyweight one, needs nothing.
 */
export function equipmentAvailable(
  equipment: ExerciseEquipment | null,
  available: readonly ExerciseEquipment[] | undefined,
): boolean {
  if (available === undefined) return true;

  if (equipment === null || equipment === "bodyweight") return true;

  return available.includes(equipment);
}
