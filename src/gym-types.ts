// Gym profile shapes (#291); src/types.ts re-exports them.

import type { ExerciseEquipment } from "./exercise-types";

/** One gym or home location and the equipment it has. */
export type Gym = {
  id: string;
  name: string;
  /** Canonical order, no duplicates; empty when nothing is saved. */
  equipment: readonly ExerciseEquipment[];
  /** The location swap suggestions and the exercise picker prefer. At most one per user. */
  active: boolean;
  created_at: string;
};
