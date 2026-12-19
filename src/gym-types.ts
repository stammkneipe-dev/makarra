// Gym profile shapes (#291, ADR-038); src/types.ts re-exports them.

import type { EquipmentId } from "./domain/equipment";
import type { GymWeights } from "./domain/gym-weights";
import type { ExerciseEquipment } from "./exercise-types";

export type { EquipmentId } from "./domain/equipment";

export type { GymWeights, WeightRange } from "./domain/gym-weights";

/** One gym or home location and the equipment it has. */
export type Gym = {
  id: string;
  name: string;
  /**
   * Coarse list for apps before ADR-038, canonical order, no duplicates; empty when nothing is
   * saved. The Worker derives it from equipment_detail.
   */
  equipment: readonly ExerciseEquipment[];
  /** Detailed equipment ids in canonical order (ADR-038). */
  equipment_detail: readonly EquipmentId[];
  /** Available loads per equipment id, optionally per exercise. */
  weights: readonly GymWeights[];
  /** Exercise ids shown here even without their equipment. */
  exercise_allow: readonly string[];
  /** Exercise ids hidden here everywhere. */
  exercise_deny: readonly string[];
  /** The location swap suggestions and the exercise picker prefer. At most one per user. */
  active: boolean;
  created_at: string;
};
