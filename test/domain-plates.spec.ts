import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";

import { platesPerSide } from "../src/domain/plates";
import type { PlatesPerSide } from "../src/domain/plates";

const expectedSchema: z.ZodType<PlatesPerSide> = z.discriminatedUnion("kind", [
  z.strictObject({ kind: z.literal("exact"), perSide: z.array(z.number()).readonly() }),
  z.strictObject({
    kind: z.literal("nearest"),
    perSide: z.array(z.number()).readonly(),
    loadKg: z.number(),
    deltaKg: z.number(),
  }),
  z.strictObject({ kind: z.literal("belowBar") }),
  z.strictObject({ kind: z.literal("noPlates") }),
]);

const vectorsSchema = z.object({
  vectors: z
    .array(
      z
        .object({
          name: z.string(),
          targetKg: z.number(),
          barKg: z.number(),
          enabledPlates: z.array(z.number()).readonly(),
          expected: expectedSchema,
        })
        .readonly(),
    )
    .readonly(),
});

const raw: unknown = JSON.parse(env.TEST_PLATES_VECTORS);
const vectors = vectorsSchema.parse(raw).vectors;

type Vector = (typeof vectors)[number];

describe("platesPerSide shared vectors", () => {
  it.each(vectors)("$name", (vector: Readonly<Vector>) => {
    expect(platesPerSide(vector.targetKg, vector.barKg, vector.enabledPlates)).toEqual(
      vector.expected,
    );
  });

  it("covers every kind", () => {
    expect(new Set(vectors.map((vector: Readonly<Vector>) => vector.expected.kind))).toEqual(
      new Set(["exact", "nearest", "belowBar", "noPlates"]),
    );
  });
});
