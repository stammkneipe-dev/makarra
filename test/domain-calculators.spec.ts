import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import {
  calculators,
  wilksScore,
  type CalculatorField,
  type CalculatorResult,
} from "../src/domain/one-rep-max";

const expectedSchema: z.ZodType<CalculatorResult> = z.discriminatedUnion("kind", [
  z.strictObject({
    kind: z.literal("invalid"),
    fields: z.array(z.enum(["bodyWeightKg", "heightCm", "ageYears", "liftKg"])).readonly(),
  }),
  z.strictObject({
    kind: z.literal("ok"),
    bmi: z.number(),
    bodyFatPercent: z.number(),
    ffmi: z.number(),
    normalizedFfmi: z.number(),
    wilks: z.number(),
    dots: z.number(),
  }),
]);

const vectorsSchema = z.object({
  vectors: z
    .array(
      z
        .object({
          name: z.string(),
          inputs: z
            .object({
              sex: z.enum(["male", "female"]),
              ageYears: z.number(),
              bodyWeightKg: z.number(),
              heightCm: z.number(),
              liftKg: z.number(),
            })
            .readonly(),
          expected: expectedSchema,
        })
        .readonly(),
    )
    .readonly(),
});

const raw: unknown = JSON.parse(env.TEST_CALCULATOR_VECTORS);
const vectors = vectorsSchema.parse(raw).vectors;

type Vector = (typeof vectors)[number];

describe("calculators shared vectors", () => {
  it.each(vectors)("$name", (vector: Readonly<Vector>) => {
    expect(calculators(vector.inputs)).toEqual(vector.expected);
  });

  it("covers both kinds and every invalid field", () => {
    const kinds = new Set(vectors.map((vector: Readonly<Vector>) => vector.expected.kind));

    const fields = new Set(vectors.flatMap((vector: Readonly<Vector>) => invalidFields(vector)));

    expect(kinds).toEqual(new Set(["ok", "invalid"]));
    expect(fields).toEqual(new Set(["bodyWeightKg", "heightCm", "ageYears", "liftKg"]));
  });
});

function invalidFields(vector: Readonly<Vector>): readonly CalculatorField[] {
  return vector.expected.kind === "invalid" ? vector.expected.fields : [];
}

describe("calculators published examples", () => {
  it("matches the Wilks example at 83 kg and a 500 kg total", () => {
    // Solvetutor's worked example: denominator 749.0643138741, so 500 / 749.0643138741 * 500.
    expect(wilksScore(500, 83, "male")).toBeCloseTo(333.7497, 3);
  });

  it("keeps BMI at the textbook value", () => {
    expect(
      calculators({ sex: "male", ageYears: 30, bodyWeightKg: 80, heightCm: 180, liftKg: 100 }),
    ).toMatchObject({
      kind: "ok",
      bmi: 24.69,
    });
  });
});
