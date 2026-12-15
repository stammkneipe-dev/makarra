import { z } from "zod";
import { canonicalEquipment } from "./domain/gyms";
import type { ExerciseEquipment } from "./exercise-types";
import { exerciseEquipmentSchema } from "./set-schemas";

const gymNameSchema = z.string().trim().min(1).max(80);

/** The equipment set of a gym; the server dedupes it and stores it in canonical order. */
export const gymEquipmentSchema = z.array(exerciseEquipmentSchema).max(8).readonly();

export const gymCreateSchema = z.strictObject({
  name: gymNameSchema,
  equipment: gymEquipmentSchema.optional(),
});

export const gymPatchSchema = z
  .strictObject({
    name: gymNameSchema.optional(),
    equipment: gymEquipmentSchema.optional(),
  })
  .refine((value) => value.name !== undefined || value.equipment !== undefined, {
    message: "Give a name or equipment.",
  });

/** An unreadable equipment column reads as []: a gym with no list is better than a failed request. */
const storedEquipmentSchema = z.array(exerciseEquipmentSchema);

/** The parsed D1 row before the active flag gets its JSON name. */
type GymRow = {
  readonly id: string;
  readonly name: string;
  readonly equipment: readonly ExerciseEquipment[];
  readonly is_active: number;
  readonly created_at: string;
};

function toGym(row: Readonly<GymRow>) {
  return {
    id: row.id,
    name: row.name,
    equipment: row.equipment,
    active: row.is_active === 1,
    created_at: row.created_at,
  };
}

/** A D1 row of gyms, parsed into the Gym shape at the boundary. */
export const gymRowSchema = z
  .object({
    id: z.string(),
    name: z.string(),
    equipment: z.string().transform((text) => {
      const parsed = storedEquipmentSchema.safeParse(JSON.parse(text));

      return canonicalEquipment(parsed.success ? parsed.data : []);
    }),
    is_active: z.number(),
    created_at: z.string(),
  })
  .transform(toGym);
