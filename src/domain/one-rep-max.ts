import type { E1rmEstimate } from "../muscle-types";

type LiftSet = Readonly<{ set_number: number; reps: number; weight_kg: number }>;

/** Epley, rounded to 2 decimals; null outside reps 1..12 or without load. */
export function epleyOneRepMax(weightKg: number, reps: number): number | null {
  if (reps < 1 || reps > 12 || weightKg <= 0) return null;

  return Math.round(weightKg * (1 + reps / 30) * 100) / 100;
}

/** The highest estimate; on a tie the set with the lower set_number. */
export function bestEstimate(sets: readonly LiftSet[]): E1rmEstimate | null {
  let best: E1rmEstimate | null = null;

  for (const set of sets) {
    const e1rm = epleyOneRepMax(set.weight_kg, set.reps);

    if (e1rm === null) continue;

    if (
      best === null ||
      e1rm > best.e1rm_kg ||
      (e1rm === best.e1rm_kg && set.set_number < best.set_number)
    ) {
      best = {
        e1rm_kg: e1rm,
        set_number: set.set_number,
        reps: set.reps,
        weight_kg: set.weight_kg,
      };
    }
  }

  return best;
}

/** Load moved: reps × weight; a time set (duration_s) moves nothing, it is a hold. */
export function setTonnage(
  set: Readonly<{ reps: number; weight_kg: number; duration_s: number | null }>,
): number {
  return set.duration_s === null ? set.reps * set.weight_kg : 0;
}

/** Rep sets only: a time set has reps 1 and no one-rep max (issue #93). */
export function repSets<S extends Readonly<{ duration_s: number | null }>>(
  sets: readonly S[],
): S[] {
  return sets.filter((set) => set.duration_s === null);
}
/**
 * Small strength and body-composition calculators next to the estimated 1RM (issue #290).
 *
 * Formulas, all in SI units:
 * - BMI: weight kg / height m² (WHO).
 * - Body fat: Deurenberg, Weststrate & Seidell 1991, Br J Nutr 65(1):105-114:
 *   `1.2 × BMI + 0.23 × age − 10.8 × sex − 5.4`, sex 1 male / 0 female. Clamped to 2–60 %.
 * - FFMI: Kouri et al. 1995, Clin J Sport Med 5(4):224-228: fat-free mass / height m²,
 *   normalized to 1.80 m with `+ 6.1 × (1.8 − height m)` for both sexes (some tools use 6.3
 *   for women; this keeps one formula on all platforms).
 * - Wilks: the original 1994 coefficients, scale 500, fifth-degree polynomial. Bodyweight is
 *   clamped to the published range (men 40–201.9 kg, women 26.51–154.53 kg), as
 *   OpenPowerlifting does.
 * - DOTS: the Konertz/BVDK 2019 coefficients, scale 500, fourth-degree polynomial. Bodyweight
 *   is clamped to men 40–210 kg and women 40–150 kg.
 *
 * Polynomials are evaluated with Horner's scheme in a fixed order, and every result is
 * rounded to two decimals, so the Swift and Kotlin ports can match bit for bit.
 * The shared vectors in `data/calculators-vectors.json` pin all three platforms together.
 */

export type CalculatorSex = "male" | "female";

export type CalculatorField = "bodyWeightKg" | "heightCm" | "ageYears" | "liftKg";

export type CalculatorResult =
  | { readonly kind: "invalid"; readonly fields: readonly CalculatorField[] }
  | {
      readonly kind: "ok";
      readonly bmi: number;
      readonly bodyFatPercent: number;
      readonly ffmi: number;
      readonly normalizedFfmi: number;
      readonly wilks: number;
      readonly dots: number;
    };

export type CalculatorInputs = Readonly<{
  sex: CalculatorSex;
  ageYears: number;
  bodyWeightKg: number;
  heightCm: number;
  liftKg: number;
}>;

export const BODY_WEIGHT_KG = { min: 30, max: 300 } as const;
export const HEIGHT_CM = { min: 100, max: 250 } as const;
export const AGE_YEARS = { min: 14, max: 100 } as const;
export const LIFT_KG = { min: 1, max: 600 } as const;

const WILKS_BODY_WEIGHT = {
  male: { min: 40, max: 201.9 },
  female: { min: 26.51, max: 154.53 },
} as const;

const DOTS_BODY_WEIGHT = {
  male: { min: 40, max: 210 },
  female: { min: 40, max: 150 },
} as const;

/** Original Wilks (1994): a + b·x + c·x² + d·x³ + e·x⁴ + f·x⁵, largest first. */
const WILKS_COEFFICIENTS = {
  male: [-216.0475144, 16.2606339, -0.002388645, -0.00113732, 7.01863e-6, -1.291e-8],
  female: [594.31747775582, -27.23842536447, 0.82112226871, -0.00930733913, 4.731582e-5, -9.054e-8],
} as const;

/** DOTS (Konertz/BVDK 2019): a + b·x + c·x² + d·x³ + e·x⁴, largest first. */
const DOTS_COEFFICIENTS = {
  male: [-307.75076, 24.0900756, -0.1918759221, 0.0007391293, -0.000001093],
  female: [-57.96288, 13.6175032, -0.1126655495, 0.0005158568, -0.0000010706],
} as const;

function round2(value: number): number {
  return Math.round(value * 100) / 100;
}

function clamp(value: number, min: number, max: number): number {
  return Math.min(max, Math.max(min, value));
}

/** Horner from the largest coefficient: c0 + x(c1 + x(c2 + …)). */
function horner(x: number, coefficients: readonly number[]): number {
  return coefficients.reduceRight((sum, coefficient) => coefficient + x * sum, 0);
}

function heightMetres(heightCm: number): number {
  return heightCm / 100;
}

export function bmi(weightKg: number, heightCm: number): number {
  const height = heightMetres(heightCm);

  return weightKg / (height * height);
}

export function bodyFatPercent(bmiValue: number, ageYears: number, sex: CalculatorSex): number {
  const sexFactor = sex === "male" ? 1 : 0;
  const estimate = 1.2 * bmiValue + 0.23 * ageYears - 10.8 * sexFactor - 5.4;

  return clamp(estimate, 2, 60);
}

export function ffmi(weightKg: number, heightCm: number, bodyFat: number): number {
  const height = heightMetres(heightCm);
  const fatFreeMass = weightKg * (1 - bodyFat / 100);

  return fatFreeMass / (height * height);
}

export function normalizedFfmi(ffmiValue: number, heightCm: number): number {
  return ffmiValue + 6.1 * (1.8 - heightMetres(heightCm));
}

export function wilksScore(liftKg: number, bodyWeightKg: number, sex: CalculatorSex): number {
  const range = WILKS_BODY_WEIGHT[sex];
  const weight = clamp(bodyWeightKg, range.min, range.max);
  const denominator = horner(weight, WILKS_COEFFICIENTS[sex]);

  return (liftKg / denominator) * 500;
}

export function dotsScore(liftKg: number, bodyWeightKg: number, sex: CalculatorSex): number {
  const range = DOTS_BODY_WEIGHT[sex];
  const weight = clamp(bodyWeightKg, range.min, range.max);
  const denominator = horner(weight, DOTS_COEFFICIENTS[sex]);

  return (liftKg / denominator) * 500;
}

function inRange(value: number, range: Readonly<{ min: number; max: number }>): boolean {
  return Number.isFinite(value) && value >= range.min && value <= range.max;
}

export function calculators(inputs: CalculatorInputs): CalculatorResult {
  const fields: CalculatorField[] = [];

  if (!inRange(inputs.bodyWeightKg, BODY_WEIGHT_KG)) fields.push("bodyWeightKg");

  if (!inRange(inputs.heightCm, HEIGHT_CM)) fields.push("heightCm");

  if (!inRange(inputs.ageYears, AGE_YEARS)) fields.push("ageYears");

  if (!inRange(inputs.liftKg, LIFT_KG)) fields.push("liftKg");

  if (fields.length > 0) return { kind: "invalid", fields };

  const bmiValue = bmi(inputs.bodyWeightKg, inputs.heightCm);
  const bodyFat = bodyFatPercent(bmiValue, inputs.ageYears, inputs.sex);
  const ffmiValue = ffmi(inputs.bodyWeightKg, inputs.heightCm, bodyFat);

  return {
    kind: "ok",
    bmi: round2(bmiValue),
    bodyFatPercent: round2(bodyFat),
    ffmi: round2(ffmiValue),
    normalizedFfmi: round2(normalizedFfmi(ffmiValue, inputs.heightCm)),
    wilks: round2(wilksScore(inputs.liftKg, inputs.bodyWeightKg, inputs.sex)),
    dots: round2(dotsScore(inputs.liftKg, inputs.bodyWeightKg, inputs.sex)),
  };
}
