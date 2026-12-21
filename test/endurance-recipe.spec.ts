import { describe, expect, it } from "vitest";

import {
  summarizeEnduranceRecipe,
  targetWatts,
  type EnduranceIssue,
  type EnduranceSummary,
} from "../src/domain/endurance-recipe";
import { enduranceRecipeSchema } from "../src/endurance-recipe-schemas";
import {
  bikeIntervals,
  block,
  cooldownStep,
  ftpPct,
  hrZone,
  meters,
  pace100m,
  paceKm,
  recoveryStep,
  runIntervals,
  runIntervalsWithFrame,
  runRecipe,
  swimIntervalsA,
  swimIntervalsB,
  swimRecipe,
  time,
  warmupStep,
  workStep,
  type RecipeFixture,
} from "./endurance-recipes";

const summaryOf = (recipe: RecipeFixture): EnduranceSummary => {
  const result = summarizeEnduranceRecipe(enduranceRecipeSchema.parse(recipe));

  if (!result.ok) throw new Error("expected a summary, got " + result.issue.code);

  return result.summary;
};

const issueOf = (recipe: RecipeFixture): EnduranceIssue => {
  const result = summarizeEnduranceRecipe(enduranceRecipeSchema.parse(recipe));

  if (result.ok) throw new Error("expected an issue");

  return result.issue;
};

const frame = (recoveryKind: "stationary" | "active") =>
  swimRecipe([
    block([warmupStep(meters(100), pace100m(120))]),
    block([
      workStep(meters(100), { target: pace100m(120) }),
      recoveryStep(time(30), { recoveryKind }),
    ]),
    block([cooldownStep(meters(100), pace100m(120))]),
  ]);

describe("summarizeEnduranceRecipe run and bike vectors", () => {
  it("sums the plan's 5.1 main part", () => {
    expect(summaryOf(runIntervals)).toEqual({
      warmup_s: 0,
      work_s: 648,
      recovery_s: 468,
      cooldown_s: 0,
      total_s: 1_116,
      work_m: 2_400,
      total_m: 3_600,
    });
  });

  it("adds the 5.1 frame and loses the total distance", () => {
    expect(summaryOf(runIntervalsWithFrame)).toEqual({
      warmup_s: 900,
      work_s: 648,
      recovery_s: 468,
      cooldown_s: 600,
      total_s: 2_616,
      work_m: 2_400,
      total_m: null,
    });
  });

  it("sums the bike example with active recovery", () => {
    expect(summaryOf(bikeIntervals)).toEqual({
      warmup_s: 900,
      work_s: 1_800,
      recovery_s: 900,
      cooldown_s: 600,
      total_s: 4_200,
      work_m: null,
      total_m: null,
    });
  });
});

describe("summarizeEnduranceRecipe swim vectors", () => {
  it("sums the swim example with standing pauses", () => {
    expect(summaryOf(swimIntervalsA)).toEqual({
      warmup_s: 480,
      work_s: 960,
      recovery_s: 160,
      cooldown_s: 240,
      total_s: 1_840,
      work_m: 800,
      total_m: 1_400,
    });
  });

  it("sums the swim example with send-off pauses", () => {
    expect(summaryOf(swimIntervalsB)).toEqual({
      warmup_s: 480,
      work_s: 960,
      recovery_s: 240,
      cooldown_s: 240,
      total_s: 1_920,
      work_m: 800,
      total_m: 1_400,
    });
  });
});

describe("summarizeEnduranceRecipe send-off", () => {
  it("keeps the send-off pause of the last repetition", () => {
    const alone = summaryOf(
      swimRecipe([block([workStep(meters(100), { target: pace100m(120), sendOff: 150 })], 8)]),
    );

    expect(alone).toEqual({
      warmup_s: 0,
      work_s: 960,
      recovery_s: 240,
      cooldown_s: 0,
      total_s: 1_200,
      work_m: 800,
      total_m: 800,
    });
  });

  it("accepts a send-off equal to the work time and creates no pause", () => {
    const summary = summaryOf(
      swimRecipe([block([workStep(meters(100), { target: pace100m(120), sendOff: 120 })])]),
    );

    expect(summary.recovery_s).toBe(0);
    expect(summary.total_s).toBe(120);
  });

  it("rejects a send-off below the work time", () => {
    const recipe = swimRecipe([
      block([workStep(meters(100), { target: pace100m(120), sendOff: 119 })]),
    ]);

    expect(issueOf(recipe)).toEqual({ code: "negative_pause", work_s: 120, send_off_s: 119 });
  });
});

describe("summarizeEnduranceRecipe rounding and ranges", () => {
  it("rounds each distance step once, half up", () => {
    expect(
      summaryOf(runRecipe([block([workStep(meters(250), { target: paceKm(271) })])])).work_s,
    ).toBe(68);
    expect(
      summaryOf(runRecipe([block([workStep(meters(100), { target: paceKm(265) })])])).work_s,
    ).toBe(27);
  });

  it("rejects a distance whose seconds leave 1 to 36000", () => {
    expect(issueOf(runRecipe([block([workStep(meters(1), { target: paceKm(1) })])]))).toEqual({
      code: "step_seconds_out_of_range",
      seconds: 0,
    });
    expect(
      issueOf(runRecipe([block([workStep(meters(100_000), { target: paceKm(3_600) })])])),
    ).toEqual({ code: "step_seconds_out_of_range", seconds: 360_000 });
  });
});

describe("summarizeEnduranceRecipe step limit", () => {
  it("accepts 300 resolved steps and rejects 301", () => {
    const blocks = Array.from({ length: 5 }, () =>
      block([workStep(time(60)), recoveryStep(time(30), { recoveryKind: "stationary" })], 30),
    );

    expect(summaryOf(runRecipe(blocks)).total_s).toBe(150 * 90);
    expect(issueOf(runRecipe([block([warmupStep(time(600))]), ...blocks]))).toEqual({
      code: "too_many_steps",
    });
  });

  it("counts send-off pauses as resolved steps", () => {
    const blocks = Array.from({ length: 5 }, () =>
      block([workStep(time(60), { sendOff: 90 })], 30),
    );

    expect(summaryOf(swimRecipe(blocks)).recovery_s).toBe(150 * 30);
    expect(issueOf(swimRecipe([block([warmupStep(time(600))]), ...blocks]))).toEqual({
      code: "too_many_steps",
    });
  });
});

describe("summarizeEnduranceRecipe distance completeness", () => {
  it("knows a total distance only when every step has one", () => {
    expect(summaryOf(frame("stationary")).total_m).toBe(300);
    expect(summaryOf(frame("active")).total_m).toBeNull();
  });

  it("has no work distance when a work step runs on time", () => {
    const summary = summaryOf(
      runRecipe([
        block([warmupStep(meters(100), paceKm(300))]),
        block([workStep(time(600))]),
        block([cooldownStep(meters(100), paceKm(300))]),
      ]),
    );

    expect(summary.work_m).toBeNull();
    expect(summary.total_m).toBeNull();
  });

  it("counts a distance recovery in the total but not as work", () => {
    const summary = summaryOf(runIntervals);

    expect(summary.work_m).toBe(2_400);
    expect(summary.total_m).toBe(3_600);
  });
});

describe("targetWatts", () => {
  it("scales the FTP and rounds half up", () => {
    expect(targetWatts(ftpPct(90), { ftp_w: 250 })).toBe(225);
    expect(targetWatts(ftpPct(90), { ftp_w: 200 })).toBe(180);
    expect(targetWatts(ftpPct(91), { ftp_w: 250 })).toBe(228);
  });

  it("shows no watts without a base or a percentage target", () => {
    expect(targetWatts(ftpPct(90))).toBeNull();
    expect(targetWatts(hrZone(2), { ftp_w: 250 })).toBeNull();
    expect(targetWatts(undefined, { ftp_w: 250 })).toBeNull();
  });
});
