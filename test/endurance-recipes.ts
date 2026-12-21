/** Builders and the example recipes from the triathlon plan (§5, §6). */

export type Measure = Readonly<{ duration_s: number }> | Readonly<{ distance_m: number }>;

export const time = (duration_s: number): Measure => ({ duration_s });

export const meters = (distance_m: number): Measure => ({ distance_m });

export type Target =
  | Readonly<{ kind: "pace_km"; seconds: number }>
  | Readonly<{ kind: "pace_100m"; seconds: number }>
  | Readonly<{ kind: "ftp_pct"; value: number }>
  | Readonly<{ kind: "hr_zone"; value: number }>
  | Readonly<{ kind: "rpe"; value: number }>;

export const paceKm = (seconds: number): Target => ({ kind: "pace_km", seconds });

export const pace100m = (seconds: number): Target => ({ kind: "pace_100m", seconds });

export const ftpPct = (value: number): Target => ({ kind: "ftp_pct", value });

export const hrZone = (value: number): Target => ({ kind: "hr_zone", value });

export const rpe = (value: number): Target => ({ kind: "rpe", value });

export const block = (steps: readonly object[], repeat = 1) => ({ repeat, steps });

type WorkExtras = Readonly<{ target?: Target; sendOff?: number }>;

export const workStep = (measure: Measure, extras: WorkExtras = {}) => ({
  role: "work",
  ...measure,
  target: extras.target,
  send_off_s: extras.sendOff,
});

type RecoveryExtras = Readonly<{ target?: Target; recoveryKind?: "stationary" | "active" }>;

export const recoveryStep = (measure: Measure, extras: RecoveryExtras = {}) => ({
  role: "recovery",
  ...measure,
  recovery_kind: extras.recoveryKind,
  target: extras.target,
});

export const warmupStep = (measure: Measure, target?: Target) => ({
  role: "warmup",
  ...measure,
  target,
});

export const cooldownStep = (measure: Measure, target?: Target) => ({
  role: "cooldown",
  ...measure,
  target,
});

export type RecipeFixture =
  | Readonly<{ version: 1; discipline: "run" | "bike"; blocks: readonly object[] }>
  | Readonly<{ version: 1; discipline: "swim"; pool_length_m: number; blocks: readonly object[] }>;

export const runRecipe = (blocks: readonly object[]): RecipeFixture => ({
  version: 1,
  discipline: "run",
  blocks,
});

export const bikeRecipe = (blocks: readonly object[]): RecipeFixture => ({
  version: 1,
  discipline: "bike",
  blocks,
});

export const swimRecipe = (blocks: readonly object[], pool = 25): RecipeFixture => ({
  version: 1,
  discipline: "swim",
  pool_length_m: pool,
  blocks,
});

/** 5.1 main part: 6× [400 m at 4:30/km + 200 m jog at 6:30/km]. */
export const runIntervals = runRecipe([
  block(
    [
      workStep(meters(400), { target: paceKm(270) }),
      recoveryStep(meters(200), { target: paceKm(390) }),
    ],
    6,
  ),
]);

/** 5.1 with its 15:00 warmup and 10:00 cooldown. */
export const runIntervalsWithFrame = runRecipe([
  block([warmupStep(time(900), hrZone(2))]),
  block(
    [
      workStep(meters(400), { target: paceKm(270) }),
      recoveryStep(meters(200), { target: paceKm(390) }),
    ],
    6,
  ),
  block([cooldownStep(time(600))]),
]);

/** 5.2: 15:00 warmup, 3× [10:00 at 90 % + 5:00 active at 50 %], 10:00 cooldown. */
export const bikeIntervals = bikeRecipe([
  block([warmupStep(time(900))]),
  block(
    [
      workStep(time(600), { target: ftpPct(90) }),
      recoveryStep(time(300), { recoveryKind: "active", target: ftpPct(50) }),
    ],
    3,
  ),
  block([cooldownStep(time(600), ftpPct(50))]),
]);

/** 5.3 A: 400 m warmup, 8× [100 m + 20 s standing pause], 200 m cooldown, 25 m pool. */
export const swimIntervalsA = swimRecipe([
  block([warmupStep(meters(400), pace100m(120))]),
  block(
    [
      workStep(meters(100), { target: pace100m(120) }),
      recoveryStep(time(20), { recoveryKind: "stationary" }),
    ],
    8,
  ),
  block([cooldownStep(meters(200), pace100m(120))]),
]);

/** 5.3 B: the same frame, but 8× 100 m on a 2:30 send-off. */
export const swimIntervalsB = swimRecipe([
  block([warmupStep(meters(400), pace100m(120))]),
  block([workStep(meters(100), { target: pace100m(120), sendOff: 150 })], 8),
  block([cooldownStep(meters(200), pace100m(120))]),
]);
