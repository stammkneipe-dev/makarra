import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

import { platesPerSide } from "../src/domain/plates";
import type { PlatesPerSide } from "../src/domain/plates";

type Vector = {
  readonly name: string;
  readonly targetKg: number;
  readonly barKg: number;
  readonly enabledPlates: readonly number[];
  readonly expected: PlatesPerSide;
};

// SAFETY: the fixture is this repo's own vectors file, bound in vitest.config.ts.
const vectors = (
  JSON.parse(env.TEST_PLATES_VECTORS) as { readonly vectors: readonly Vector[] }
).vectors;

describe("platesPerSide shared vectors", () => {
  for (const vector of vectors) {
    it(vector.name, () => {
      expect(platesPerSide(vector.targetKg, vector.barKg, vector.enabledPlates)).toEqual(
        vector.expected,
      );
    });
  }

  it("covers every kind", () => {
    expect(new Set(vectors.map((vector) => vector.expected.kind))).toEqual(
      new Set(["exact", "nearest", "belowBar", "noPlates"]),
    );
  });
});
