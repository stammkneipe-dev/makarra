import { activeGym } from "../db/gyms";
import type { EquipmentId } from "../domain/equipment";
import { applyCoarsePatch, canonicalDetail, coarseList, expandCoarse } from "../domain/equipment";
import { exerciseNeeds, type NeedsSource } from "../domain/exercise-needs";
import { EXERCISE_NEEDS_OVERRIDES } from "../domain/exercise-needs-overrides";
import { weightLadder, weightsFor } from "../domain/gym-weights";
import type { GymFilter } from "../domain/gyms";
import { NO_GYM_FILTER } from "../domain/gyms";
import type { ExerciseEquipment } from "../exercise-types";
import type { GymPatch } from "../gym-schemas";
import type { Gym } from "../gym-types";
import type { ErrorBody } from "../types";

/** The active gym's filter for lists, pickers and suggestions (ADR-038). */
export function filterOf(gym: Readonly<Gym> | undefined): GymFilter {
  if (gym === undefined) return NO_GYM_FILTER;

  const empty = gym.equipment_detail.length === 0 && gym.equipment.length === 0;

  return {
    available: empty ? undefined : gym.equipment_detail,
    allow: gym.exercise_allow,
    deny: gym.exercise_deny,
  };
}

export async function activeGymFilter(
  db: Readonly<D1Database>,
  userId: string,
): Promise<GymFilter> {
  return filterOf(await activeGym(db, userId));
}

/**
 * Every load the active gym has for an exercise, ascending; undefined without a gym or a list for
 * its equipment, so progression keeps its fixed step.
 */
export async function exerciseLadder(
  db: Readonly<D1Database>,
  userId: string,
  exercise: Readonly<NeedsSource>,
): Promise<readonly number[] | undefined> {
  const gym = await activeGym(db, userId);

  if (gym === undefined || gym.weights.length === 0) return undefined;

  const needs = exerciseNeeds(exercise, EXERCISE_NEEDS_OVERRIDES);

  const ranges = weightsFor(
    exercise.id,
    needs.kind === "mapped" ? needs.needs : undefined,
    gym.weights,
  );

  return ranges === undefined ? undefined : weightLadder(ranges);
}

type EquipmentInput = {
  readonly equipment?: readonly ExerciseEquipment[] | undefined;
  readonly equipment_detail?: readonly EquipmentId[] | undefined;
};

/**
 * Both equipment lists after a write (ADR-038). Detail wins when given and derives the coarse list
 * (bodyweight kept as the request or the old list had it); an old app sending only the coarse list
 * changes the detail by applyCoarsePatch, so its picks of benches and racks survive.
 */
export function nextEquipment(
  current: Readonly<Pick<Gym, "equipment" | "equipment_detail">>,
  input: Readonly<EquipmentInput>,
): Pick<Gym, "equipment" | "equipment_detail"> {
  const bodyweight = (input.equipment ?? current.equipment).includes("bodyweight");

  if (input.equipment_detail !== undefined) {
    const detail = canonicalDetail(input.equipment_detail);

    return { equipment_detail: detail, equipment: coarseList(detail, bodyweight) };
  }

  if (input.equipment === undefined) return current;

  const detail =
    current.equipment_detail.length === 0 && current.equipment.length === 0
      ? expandCoarse(input.equipment)
      : applyCoarsePatch(current.equipment_detail, input.equipment);

  return { equipment_detail: detail, equipment: coarseList(detail, bodyweight) };
}

/** The gym after a PATCH; omitted fields stay. */
export function patchedGym(gym: Readonly<Gym>, patch: Readonly<GymPatch>): Gym {
  return {
    ...gym,
    ...nextEquipment(gym, patch),
    name: patch.name ?? gym.name,
    weights: patch.weights ?? gym.weights,
    exercise_allow: patch.exercise_allow ?? gym.exercise_allow,
    exercise_deny: patch.exercise_deny ?? gym.exercise_deny,
  };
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
