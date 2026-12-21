import { describe, expect, it } from "vitest";

import {
  enduranceParamsSchema,
  enduranceRecipeSchema as schema,
  enduranceTargetSchema,
} from "../src/endurance-recipe-schemas";
import {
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
  runRecipe,
  swimRecipe,
  time,
  warmupStep,
  workStep,
} from "./endurance-recipes";

const minimalRun = runRecipe([block([workStep(time(600), { target: hrZone(2) })])]);

const minimalSwim = (pool = 25) =>
  swimRecipe([block([workStep(meters(100), { target: pace100m(120) })])], pool);

describe("enduranceRecipeSchema send-off", () => {
  it("rejects a send-off outside a swim work step without recovery", () => {
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { sendOff: 120 })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        swimRecipe([
          block([
            workStep(meters(100), { target: pace100m(120) }),
            { role: "recovery", duration_s: 20, recovery_kind: "stationary", send_off_s: 150 },
          ]),
        ]),
      ).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        swimRecipe([
          block([
            workStep(meters(100), { target: pace100m(120), sendOff: 150 }),
            recoveryStep(time(20), { recoveryKind: "stationary" }),
          ]),
        ]),
      ).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        swimRecipe([
          block([{ role: "warmup", duration_s: 300, send_off_s: 120 }]),
          block([workStep(time(60))]),
        ]),
      ).success,
    ).toBe(false);
  });
});

describe("enduranceRecipeSchema recovery_kind", () => {
  it("rejects a recovery without or with a misplaced recovery_kind", () => {
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600)), recoveryStep(time(60))])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([block([{ role: "work", duration_s: 600, recovery_kind: "stationary" }])]),
      ).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([
          block([
            workStep(time(600)),
            recoveryStep(meters(200), { recoveryKind: "stationary", target: paceKm(390) }),
          ]),
        ]),
      ).success,
    ).toBe(false);
  });
});

describe("enduranceRecipeSchema discipline", () => {
  it("rejects distance on the bike", () => {
    expect(
      schema.safeParse(
        bikeRecipe([block([{ role: "work", distance_m: 1_000, target: hrZone(2) }])]),
      ).success,
    ).toBe(false);
  });

  it("rejects distance without the matching pace", () => {
    expect(
      schema.safeParse(runRecipe([block([workStep(meters(400), { target: rpe(8) })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(meters(400), { target: pace100m(120) })])]))
        .success,
    ).toBe(false);
    expect(
      schema.safeParse(swimRecipe([block([workStep(meters(100), { target: paceKm(300) })])]))
        .success,
    ).toBe(false);
    expect(schema.safeParse(swimRecipe([block([workStep(meters(100))])])).success).toBe(false);
  });

  it("rejects distance without pace in warmup, jog and cooldown", () => {
    expect(
      schema.safeParse(runRecipe([block([warmupStep(meters(400))]), block([workStep(time(600))])]))
        .success,
    ).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([block([workStep(time(600))]), block([recoveryStep(meters(200))])]),
      ).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([block([workStep(time(600))]), block([cooldownStep(meters(400))])]),
      ).success,
    ).toBe(false);
  });
});

describe("enduranceRecipeSchema target discipline", () => {
  it("rejects a pace or FTP target on the wrong discipline", () => {
    expect(
      schema.safeParse(bikeRecipe([block([workStep(time(600), { target: paceKm(300) })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: ftpPct(90) })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(swimRecipe([block([workStep(time(600), { target: ftpPct(90) })])])).success,
    ).toBe(false);
  });
});

describe("enduranceRecipeSchema pool length", () => {
  it("requires 10 to 100 m for swimming and nothing for the others", () => {
    expect(
      schema.safeParse({
        version: 1,
        discipline: "swim",
        blocks: [block([workStep(meters(100), { target: pace100m(120) })])],
      }).success,
    ).toBe(false);
    expect(schema.safeParse({ ...minimalRun, pool_length_m: 25 }).success).toBe(false);
    expect(schema.safeParse(minimalSwim(9)).success).toBe(false);
    expect(schema.safeParse(minimalSwim(101)).success).toBe(false);
    expect(schema.safeParse(minimalSwim(10)).success).toBe(true);
    expect(schema.safeParse(minimalSwim(100)).success).toBe(true);
  });

  it("rejects a swim distance that is not whole pool lengths", () => {
    expect(
      schema.safeParse(swimRecipe([block([workStep(meters(110), { target: pace100m(120) })])], 25))
        .success,
    ).toBe(false);
    expect(
      schema.safeParse(
        swimRecipe([
          block([warmupStep(meters(30), pace100m(120))]),
          block([workStep(meters(100), { target: pace100m(120) })]),
        ]),
      ).success,
    ).toBe(false);
    expect(
      schema.safeParse(swimRecipe([block([workStep(meters(125), { target: pace100m(120) })])], 25))
        .success,
    ).toBe(true);
  });
});

describe("enduranceRecipeSchema target ranges", () => {
  it("bounds pace targets", () => {
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: paceKm(0) })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: paceKm(3_601) })])]))
        .success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: paceKm(1) })])])).success,
    ).toBe(true);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: paceKm(3_600) })])]))
        .success,
    ).toBe(true);
  });

  it("bounds FTP percentages, HR zones and RPE", () => {
    expect(
      schema.safeParse(bikeRecipe([block([workStep(time(600), { target: ftpPct(0) })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(bikeRecipe([block([workStep(time(600), { target: ftpPct(301) })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(bikeRecipe([block([workStep(time(600), { target: ftpPct(300) })])])).success,
    ).toBe(true);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: hrZone(0) })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: hrZone(6) })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: rpe(0) })])])).success,
    ).toBe(false);
    expect(
      schema.safeParse(runRecipe([block([workStep(time(600), { target: rpe(11) })])])).success,
    ).toBe(false);
  });
});

describe("enduranceRecipeSchema target shape", () => {
  it("rejects a target with a wrong or missing field", () => {
    expect(
      schema.safeParse(
        runRecipe([block([{ role: "work", duration_s: 600, target: { kind: "pace_km" } }])]),
      ).success,
    ).toBe(false);
    expect(
      schema.safeParse(
        runRecipe([
          block([{ role: "work", duration_s: 600, target: { kind: "pace_km", value: 5 } }]),
        ]),
      ).success,
    ).toBe(false);
  });
});

describe("enduranceTargetSchema", () => {
  it("accepts each kind and rejects an unknown one", () => {
    for (const target of [paceKm(300), pace100m(120), ftpPct(90), hrZone(2), rpe(5)]) {
      expect(enduranceTargetSchema.safeParse(target).success).toBe(true);
    }

    expect(enduranceTargetSchema.safeParse({ kind: "watts", value: 200 }).success).toBe(false);
  });
});

describe("enduranceParamsSchema", () => {
  it("accepts an optional FTP between 1 and 2000 W", () => {
    expect(enduranceParamsSchema.safeParse({}).success).toBe(true);
    expect(enduranceParamsSchema.safeParse({ ftp_w: 1 }).success).toBe(true);
    expect(enduranceParamsSchema.safeParse({ ftp_w: 2_000 }).success).toBe(true);
  });

  it("rejects a foreign field or an FTP out of range", () => {
    expect(enduranceParamsSchema.safeParse({ ftp_w: 0 }).success).toBe(false);
    expect(enduranceParamsSchema.safeParse({ ftp_w: 2_001 }).success).toBe(false);
    expect(enduranceParamsSchema.safeParse({ ftp_w: 250.5 }).success).toBe(false);
    expect(enduranceParamsSchema.safeParse({ ftp_w: 250, other: 1 }).success).toBe(false);
  });
});
