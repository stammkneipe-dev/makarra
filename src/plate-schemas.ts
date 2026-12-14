import { z } from "zod";
import { ALL_PLATES_KG } from "./domain/plates";

/** One plate denomination in kg (ADR-029). */
export const plateKgSchema = z.union([
  z.literal(25),
  z.literal(20),
  z.literal(15),
  z.literal(10),
  z.literal(5),
  z.literal(2.5),
  z.literal(1.25),
]);

/** Enabled plates, stored canonical: known values only, deduplicated, largest first. */
export const enabledPlatesSchema = z
  .array(plateKgSchema)
  .max(7)
  .transform((values: readonly z.infer<typeof plateKgSchema>[]): readonly number[] =>
    ALL_PLATES_KG.filter((plate) => values.some((value) => value === plate)),
  );

export const plateColorKeySchema = z.enum([
  "red",
  "blue",
  "yellow",
  "green",
  "white",
  "black",
  "silver",
  "orange",
  "purple",
]);

const plateColorDenoms = ["25", "20", "15", "10", "5", "2.5", "1.25"] as const;

/**
 * Color overrides by plate denomination (ADR-029). Unknown denominations or color
 * keys are dropped, so a key a newer client invented reads back as the standard
 * color instead of failing an older server or app.
 */
export const plateColorsSchema = z
  .record(z.string(), z.string())
  .transform((record: Readonly<Record<string, string>>): PlateColors => {
    const colors: Partial<
      Record<(typeof plateColorDenoms)[number], z.infer<typeof plateColorKeySchema>>
    > = {};

    for (const denom of plateColorDenoms) {
      const value = record[denom];
      const parsed = plateColorKeySchema.safeParse(value);

      if (parsed.success) colors[denom] = parsed.data;
    }

    return colors;
  });

/** Color overrides by denomination, as `Profile.plate_colors` carries them (ADR-029). */
export type PlateColors = Readonly<
  Partial<Record<(typeof plateColorDenoms)[number], z.infer<typeof plateColorKeySchema>>>
>;

export const barWeightSchema = z
  .number()
  .min(0)
  .max(50)
  .refine((value) => Math.round(value * 100) % 50 === 0, {
    message: "bar_weight_kg must be a multiple of 0.5",
  });
