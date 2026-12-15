import { activeGym } from "../db/gyms";
import type { ExerciseEquipment } from "../exercise-types";
import type { ErrorBody } from "../types";

/**
 * The equipment of the active gym, or undefined when there is no active gym or it has no list yet.
 * Undefined means "no preference", not "nothing available": the picker and the swap ranking keep
 * every exercise then (#291).
 */
export async function availableEquipment(
  db: Readonly<D1Database>,
  userId: string,
): Promise<readonly ExerciseEquipment[] | undefined> {
  const gym = await activeGym(db, userId);

  if (gym === undefined || gym.equipment.length === 0) return undefined;

  return gym.equipment;
}

/** The 409 for a gym name the user already uses. */
export function gymNameTaken(): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "A gym with that name already exists.",
      details: { reason: "name_taken" },
    },
  };
}
