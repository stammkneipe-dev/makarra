import { z } from "zod";
import { canonicalDetail, EQUIPMENT_IDS } from "./domain/equipment";
import { canonicalEquipment } from "./domain/gyms";
import type { ExerciseEquipment } from "./exercise-types";
import type { Gym, GymWeights } from "./gym-types";
import { exerciseEquipmentSchema, exerciseIdSchema } from "./set-schemas";

const gymNameSchema = z.string().trim().min(1).max(80);

/** The equipment set of a gym; the server dedupes it and stores it in canonical order. */
export const gymEquipmentSchema = z.array(exerciseEquipmentSchema).max(8).readonly();

export const equipmentIdSchema = z.enum(EQUIPMENT_IDS);

/** The detailed equipment set (ADR-038); deduped and sorted like the coarse one. */
export const gymEquipmentDetailSchema = z.array(equipmentIdSchema).max(100).readonly();

const kgSchema = z.number().min(0).max(500);

export const weightRangeSchema = z
  .strictObject({ min_kg: kgSchema, max_kg: kgSchema, step_kg: z.number().min(0.25).max(100) })
  .refine((range) => range.max_kg >= range.min_kg, { message: "max_kg below min_kg." })
  .refine((range) => (range.max_kg - range.min_kg) / range.step_kg <= 400, {
    message: "At most 400 steps per range.",
  })
  .readonly();

export const gymWeightsSchema = z
  .strictObject({
    equipment: equipmentIdSchema,
    exercise_id: exerciseIdSchema.nullable().default(null),
    ranges: z.array(weightRangeSchema).min(1).max(10).readonly(),
  })
  .readonly();

/** One entry per (equipment, exercise_id). */
function weightsDistinct(list: readonly Readonly<GymWeights>[]): boolean {
  const keys = new Set(list.map((entry) => entry.equipment + "\u0000" + (entry.exercise_id ?? "")));

  return keys.size === list.length;
}

const gymWeightsListSchema = z
  .array(gymWeightsSchema)
  .max(100)
  .readonly()
  .refine(weightsDistinct, { message: "Each equipment and exercise once." });

const exerciseIdListSchema = z.array(exerciseIdSchema).max(500).readonly();

const gymFields = {
  name: gymNameSchema,
  equipment: gymEquipmentSchema.optional(),
  equipment_detail: gymEquipmentDetailSchema
    .optional()
    .describe("Replaces equipment when both are given; equipment is then derived"),
  weights: gymWeightsListSchema.optional(),
  exercise_allow: exerciseIdListSchema.optional(),
  exercise_deny: exerciseIdListSchema.optional(),
};

function rulesDisjoint(value: {
  readonly exercise_allow?: readonly string[] | undefined;
  readonly exercise_deny?: readonly string[] | undefined;
}): boolean {
  const deny = new Set(value.exercise_deny ?? []);

  return (value.exercise_allow ?? []).every((id) => !deny.has(id));
}

const DISJOINT = { message: "An exercise is either allowed or denied." };

export const gymCreateSchema = z.strictObject(gymFields).refine(rulesDisjoint, DISJOINT);

export const gymPatchSchema = z
  .strictObject({ ...gymFields, name: gymNameSchema.optional() })
  .refine((value) => Object.values(value).some((field) => field !== undefined), {
    message: "Give at least one field.",
  })
  .refine(rulesDisjoint, DISJOINT);

export type GymPatch = z.infer<typeof gymPatchSchema>;

const storedWeightsSchema = z.array(gymWeightsSchema).readonly();

const storedIdsSchema = z.array(z.string()).readonly();

const storedCoarseSchema = z.array(exerciseEquipmentSchema).readonly();

/** JSON columns of gyms; unreadable text or a wrong shape reads as []. */
function idsColumn(text: string): readonly string[] {
  try {
    const parsed = storedIdsSchema.safeParse(JSON.parse(text));

    return parsed.success ? parsed.data : [];
  } catch {
    return [];
  }
}

function coarseColumn(text: string): readonly ExerciseEquipment[] {
  try {
    const parsed = storedCoarseSchema.safeParse(JSON.parse(text));

    return parsed.success ? parsed.data : [];
  } catch {
    return [];
  }
}

function weightsColumn(text: string): readonly GymWeights[] {
  try {
    const parsed = storedWeightsSchema.safeParse(JSON.parse(text));

    return parsed.success ? parsed.data : [];
  } catch {
    return [];
  }
}

type GymColumns = {
  readonly id: string;
  readonly name: string;
  readonly equipment: string;
  readonly equipment_detail: string;
  readonly weights: string;
  readonly exercise_allow: string;
  readonly exercise_deny: string;
  readonly is_active: number;
  readonly created_at: string;
};

/**
 * Unreadable JSON columns read as []: a gym with no list is better than a failed request. Stored
 * detail skips ids a newer Worker wrote and this one does not know.
 */
function toGym(row: Readonly<GymColumns>): Gym {
  const known = idsColumn(row.equipment_detail);

  return {
    id: row.id,
    name: row.name,
    equipment: canonicalEquipment(coarseColumn(row.equipment)),
    equipment_detail: canonicalDetail(EQUIPMENT_IDS.filter((id) => known.includes(id))),
    weights: weightsColumn(row.weights),
    exercise_allow: idsColumn(row.exercise_allow),
    exercise_deny: idsColumn(row.exercise_deny),
    active: row.is_active === 1,
    created_at: row.created_at,
  };
}

/** A D1 row of gyms, parsed into the Gym shape at the boundary. */
export const gymRowSchema = z
  .object({
    id: z.string(),
    name: z.string(),
    equipment: z.string(),
    equipment_detail: z.string(),
    weights: z.string(),
    exercise_allow: z.string(),
    exercise_deny: z.string(),
    is_active: z.number(),
    created_at: z.string(),
  })
  .transform(toGym);
