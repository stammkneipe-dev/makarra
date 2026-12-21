import { describe, expect, it } from "vitest";

import { enduranceRecipeSchema as schema } from "../src/endurance-recipe-schemas";
import {
  bikeIntervals,
  bikeRecipe,
  block,
  cooldownStep,
  ftpPct,
  hrZone,
  meters,
  pace100m,
  paceKm,
  recoveryStep,
  rpe,
  runIntervals,
  runIntervalsWithFrame,
  runRecipe,
  swimIntervalsA,
  swimIntervalsB,
  swimRecipe,
  time,
  warmupStep,
  workStep,
} from "./endurance-recipes";

const minimalRun = runRecipe([block([workStep(time(600), { target: hrZone(2) })])]);

describe("enduranceRecipeSchema", () => {
  it("accepts the plan's example recipes", () => {
    for (const recipe of [
      runIntervals,
      runIntervalsWithFrame,
      bikeIntervals,
      swimIntervalsA,
      swimIntervalsB,
    ]) {
      expect(schema.safeParse(recipe).success).toBe(true);
    }
  });

  it("accepts warmup, work and cooldown in order", () => {
    const recipe = runRecipe([
      block([warmupStep(time(600))]),
      block([workStep(time(600))]),
      block([cooldownStep(time(600))]),
    ]);

    expect(schema.safeParse(recipe).success).toBe(true);
  });

  it("accepts a send-off without an explicit recovery", () => {
    const recipe = swimRecipe([
      block([workStep(meters(100), { target: pace100m(120), sendOff: 150 })]),
    ]);

    expect(schema.safeParse(recipe).success).toBe(true);
  });
});

describe("enduranceRecipeSchema targets", () => {
  it("accepts every target kind on its discipline", () => {
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: paceKm(300) })])])).success,
    ).toBe(true);
    expect(
      schema.safeParse(swimRecipe([block([workStep(time(600), { target: pace100m(120) })])]))
        .success,
    ).toBe(true);
    expect(
      schema.safeParse(bikeRecipe([block([workStep(time(600), { target: ftpPct(90) })])])).success,
    ).toBe(true);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: hrZone(5) })])])).success,
    ).toBe(true);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: rpe(10) })])])).success,
    ).toBe(true);
  });

  it("accepts stationary and active time-based recovery", () => {
    for (const recoveryKind of ["stationary", "active"]) {
      const recipe = runRecipe([
        block([workStep(time(600)), recoveryStep(time(60), { recoveryKind })]),
      ]);

      expect(schema.safeParse(recipe).success).toBe(true);
    }
  });
});

describe("enduranceRecipeSchema shape", () => {
  it("rejects an unknown version or discipline", () => {
    expect(schema.safeParse({ ...minimalRun, version: 2 }).success).toBe(false);
    expect(schema.safeParse({ ...minimalRun, discipline: "row" }).success).toBe(false);
  });

  it("rejects an unknown field at every level", () => {
    expect(schema.safeParse({ ...minimalRun, note: "x" }).success).toBe(false);
    expect(
      schema.safeParse(runRecipe([{ ...block([workStep(time(600))]), note: "x" }])).success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([{ ...workStep(time(600)), note: "x" }])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([
          block([{ role: "work", duration_s: 600, target: { kind: "rpe", value: 5, note: "x" } }]),
        ]),
      ).success,
    ).toBe(false);
  });

  it("rejects block count and repeat bounds", () => {
    expect(schema.safeParse(runRecipe([])).success).toBe(false);
    expect(
      schema.safeParse(runRecipe(Array.from({ length: 31 }, () => block([workStep(time(60))]))))
        .success,
    ).toBe(false);
    expect(schema.safeParse(runRecipe([block([workStep(time(600))], 0)])).success).toBe(false);
    expect(schema.safeParse(runRecipe([block([workStep(time(600))], 31)])).success).toBe(false);
    expect(schema.safeParse(runRecipe([block([workStep(time(600))], 1.5)])).success).toBe(false);
  });
});

describe("enduranceRecipeSchema warmup and cooldown", () => {
  it("rejects a warmup or cooldown that breaks its place", () => {
    expect(
      schema.safeParse(runRecipe([block([warmupStep(time(600))], 2), block([workStep(time(600))])]))
        .success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600))]), block([warmupStep(time(600))])]))
        .success,
    ).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([
          block([warmupStep(time(600))]),
          block([warmupStep(time(600))]),
          block([workStep(time(600))]),
        ]),
      ).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([
          block([workStep(time(600))]),
          block([cooldownStep(time(600))]),
          block([workStep(time(600))]),
        ]),
      ).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([
          block([workStep(time(600))]),
          block([cooldownStep(time(600))]),
          block([cooldownStep(time(600))]),
        ]),
      ).success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([warmupStep(time(600)), workStep(time(600))])])).success,
    ).toBe(false);
  });
});

describe("enduranceRecipeSchema without work", () => {
  it("rejects a recipe without work", () => {
    expect(schema.safeParse(runRecipe([block([warmupStep(time(600))])])).success).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([block([warmupStep(time(600))]), block([cooldownStep(time(600))])]),
      ).success,
    ).toBe(false);
  });
});

describe("enduranceRecipeSchema work blocks", () => {
  it("rejects a malformed work block", () => {
    expect(
      schema.safeParse(
        runRecipe([
          block([workStep(time(600))]),
          block([recoveryStep(time(60), { recoveryKind: "stationary" })]),
        ]),
      ).success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600)), workStep(time(600))])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([
          block([
            workStep(time(600)),
            recoveryStep(time(60), { recoveryKind: "stationary" }),
            workStep(time(60)),
          ]),
        ]),
      ).success,
    ).toBe(false);
    expect(schema.safeParse(runRecipe([block([])])).success).toBe(false);
  });
});

describe("enduranceRecipeSchema steps", () => {
  it("rejects a step without exactly one measure", () => {
    expect(schema.safeParse(runRecipe([block([{ role: "work" }])])).success).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([
          block([{ role: "work", duration_s: 600, distance_m: 100, target: paceKm(300) }]),
        ]),
      ).success,
    ).toBe(false);
  });

  it("rejects out-of-range measures", () => {
    expect(schema.safeParse(runRecipe([block([workStep(time(0))])])).success).toBe(false);
    expect(schema.safeParse(runRecipe([block([workStep(time(36_001))])])).success).toBe(false);
    expect(schema.safeParse(runRecipe([block([workStep(time(600.5))])])).success).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(meters(0), { target: paceKm(300) })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(meters(100_001), { target: paceKm(300) })])]))
        .success,
    ).toBe(false);
  });
});
