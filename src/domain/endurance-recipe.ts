import type {
  EnduranceDiscipline,
  EnduranceParams,
  EnduranceRecipe,
  EnduranceStep,
  EnduranceTarget,
} from "../endurance-recipe-schemas";

const MAX_RESOLVED_STEPS = 300;
const MAX_STEP_SECONDS = 36_000;

/** Planned totals of a recipe. A null distance means at least one step has no known distance. */
export type EnduranceSummary = Readonly<{
  warmup_s: number;
  work_s: number;
  recovery_s: number;
  cooldown_s: number;
  total_s: number;
  work_m: number | null;
  total_m: number | null;
}>;

export type EnduranceIssue =
  | Readonly<{ code: "too_many_steps" }>
  | Readonly<{ code: "step_seconds_out_of_range"; seconds: number }>
  | Readonly<{ code: "negative_pause"; work_s: number; send_off_s: number }>
  | Readonly<{ code: "invalid_step" }>;

export type EnduranceSummaryResult =
  | Readonly<{ ok: true; summary: EnduranceSummary }>
  | Readonly<{ ok: false; issue: EnduranceIssue }>;

type Totals = Readonly<{
  warmupS: number;
  workS: number;
  recoveryS: number;
  cooldownS: number;
  steps: number;
  workM: number;
  workMComplete: boolean;
  totalM: number;
  totalMComplete: boolean;
}>;

type StepResult =
  | Readonly<{ ok: true; totals: Totals }>
  | Readonly<{ ok: false; issue: EnduranceIssue }>;

const EMPTY_TOTALS: Totals = {
  warmupS: 0,
  workS: 0,
  recoveryS: 0,
  cooldownS: 0,
  steps: 0,
  workM: 0,
  workMComplete: true,
  totalM: 0,
  totalMComplete: true,
};

/** Rounds a non-negative integer quotient half up; the denominator is even. */
function roundHalfUp(numerator: number, denominator: number): number {
  return Math.floor((numerator + denominator / 2) / denominator);
}

function stepSeconds(step: EnduranceStep, discipline: EnduranceDiscipline): number | null {
  if (step.duration_s !== undefined) return step.duration_s;

  const target = step.target;

  if (step.distance_m === undefined || target === undefined) return null;

  if (target.kind !== "pace_km" && target.kind !== "pace_100m") return null;

  return roundHalfUp(step.distance_m * target.seconds, discipline === "run" ? 1_000 : 100);
}

/** The distance a step covers: its own, zero for a standing pause, unknown otherwise. */
function stepMeters(step: EnduranceStep): number | null {
  if (step.distance_m !== undefined) return step.distance_m;

  if (step.role === "recovery" && step.recovery_kind === "stationary") return 0;

  return null;
}

function addRole(totals: Totals, role: EnduranceStep["role"], seconds: number): Totals {
  if (role === "warmup") return { ...totals, warmupS: totals.warmupS + seconds };

  if (role === "work") return { ...totals, workS: totals.workS + seconds };

  if (role === "recovery") return { ...totals, recoveryS: totals.recoveryS + seconds };

  return { ...totals, cooldownS: totals.cooldownS + seconds };
}

function addMeters(totals: Totals, role: EnduranceStep["role"], meters: number | null): Totals {
  const totalMComplete = totals.totalMComplete && meters !== null;
  const totalM = meters === null ? totals.totalM : totals.totalM + meters;

  if (role !== "work") return { ...totals, totalM, totalMComplete };

  const workMComplete = totals.workMComplete && meters !== null;
  const workM = meters === null ? totals.workM : totals.workM + meters;

  return { ...totals, totalM, totalMComplete, workM, workMComplete };
}

function sumSendOff(totals: Totals, step: EnduranceStep, seconds: number): StepResult {
  if (step.send_off_s === undefined) return { ok: true, totals };

  const pause = step.send_off_s - seconds;

  if (pause < 0) {
    return {
      ok: false,
      issue: { code: "negative_pause", work_s: seconds, send_off_s: step.send_off_s },
    };
  }

  if (pause === 0) return { ok: true, totals };

  const steps = totals.steps + 1;

  if (steps > MAX_RESOLVED_STEPS) return { ok: false, issue: { code: "too_many_steps" } };

  return { ok: true, totals: { ...totals, steps, recoveryS: totals.recoveryS + pause } };
}

function sumStep(totals: Totals, step: EnduranceStep, discipline: EnduranceDiscipline): StepResult {
  const steps = totals.steps + 1;

  if (steps > MAX_RESOLVED_STEPS) return { ok: false, issue: { code: "too_many_steps" } };

  const seconds = stepSeconds(step, discipline);

  if (seconds === null) return { ok: false, issue: { code: "invalid_step" } };

  if (seconds < 1 || seconds > MAX_STEP_SECONDS) {
    return { ok: false, issue: { code: "step_seconds_out_of_range", seconds } };
  }

  const counted = addRole({ ...totals, steps }, step.role, seconds);

  return sumSendOff(addMeters(counted, step.role, stepMeters(step)), step, seconds);
}

function* resolvedSteps(recipe: EnduranceRecipe): Generator<EnduranceStep> {
  for (const block of recipe.blocks) {
    for (let repetition = 1; repetition <= block.repeat; repetition += 1) {
      yield* block.steps;
    }
  }
}

function summarize(totals: Totals): EnduranceSummary {
  return {
    warmup_s: totals.warmupS,
    work_s: totals.workS,
    recovery_s: totals.recoveryS,
    cooldown_s: totals.cooldownS,
    total_s: totals.warmupS + totals.workS + totals.recoveryS + totals.cooldownS,
    work_m: totals.workMComplete ? totals.workM : null,
    total_m: totals.totalMComplete ? totals.totalM : null,
  };
}

/**
 * Sums a parsed recipe: every repetition includes its recovery, also the last. A send-off pause is
 * the send-off interval minus the work time and counts as a recovery step unless it is zero. The
 * recipe schema rejects the shapes this function cannot count; the invalid_step branch keeps the
 * function total for hand-built input.
 */
export function summarizeEnduranceRecipe(recipe: EnduranceRecipe): EnduranceSummaryResult {
  let totals = EMPTY_TOTALS;

  for (const step of resolvedSteps(recipe)) {
    const result = sumStep(totals, step, recipe.discipline);

    if (!result.ok) return result;

    totals = result.totals;
  }

  return { ok: true, summary: summarize(totals) };
}

/**
 * Watts for a bike percentage target: FTP × percent / 100, rounded half up. Null without an FTP
 * base or for a target that is not a percentage.
 */
export function targetWatts(
  target: EnduranceTarget | undefined,
  params: EnduranceParams = {},
): number | null {
  if (target?.kind !== "ftp_pct" || params.ftp_w === undefined) return null;

  return roundHalfUp(target.value * params.ftp_w, 100);
}
