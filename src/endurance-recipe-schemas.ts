import { z } from "zod";

const durationSchema = z.number().int().min(1).max(36_000);
const distanceSchema = z.number().int().min(1).max(100_000);
const poolLengthSchema = z.number().int().min(10).max(100);
const paceSecondsSchema = z.number().int().min(1).max(3_600);

/** Optional calculation parameter for bike targets in watts. */
export const ftpWattSchema = z.number().int().min(1).max(2_000);

export const enduranceParamsSchema = z.strictObject({ ftp_w: ftpWattSchema.optional() }).readonly();

export type EnduranceParams = z.infer<typeof enduranceParamsSchema>;

export const enduranceTargetSchema = z.union([
  z.strictObject({ kind: z.literal("pace_km"), seconds: paceSecondsSchema }).readonly(),
  z.strictObject({ kind: z.literal("pace_100m"), seconds: paceSecondsSchema }).readonly(),
  z
    .strictObject({ kind: z.literal("ftp_pct"), value: z.number().int().min(1).max(300) })
    .readonly(),
  z.strictObject({ kind: z.literal("hr_zone"), value: z.number().int().min(1).max(5) }).readonly(),
  z.strictObject({ kind: z.literal("rpe"), value: z.number().int().min(1).max(10) }).readonly(),
]);

export type EnduranceTarget = z.infer<typeof enduranceTargetSchema>;

const stepObjectSchema = z
  .strictObject({
    role: z.enum(["warmup", "work", "recovery", "cooldown"]),
    duration_s: durationSchema.optional(),
    distance_m: distanceSchema.optional(),
    recovery_kind: z.enum(["stationary", "active"]).optional(),
    send_off_s: durationSchema.optional(),
    target: enduranceTargetSchema.optional(),
  })
  .readonly();

export type EnduranceStep = z.infer<typeof stepObjectSchema>;

function hasOneMeasure(step: EnduranceStep): boolean {
  return (step.duration_s === undefined) !== (step.distance_m === undefined);
}

function sendOffOnWork(step: EnduranceStep): boolean {
  return step.send_off_s === undefined || step.role === "work";
}

function recoveryKindOnTimeRecovery(step: EnduranceStep): boolean {
  if (step.recovery_kind === undefined) return true;

  return step.role === "recovery" && step.duration_s !== undefined;
}

function timeRecoveryHasKind(step: EnduranceStep): boolean {
  if (step.role !== "recovery" || step.duration_s === undefined) return true;

  return step.recovery_kind !== undefined;
}

const stepSchema = stepObjectSchema
  .refine(hasOneMeasure, { message: "Exactly one of duration_s or distance_m." })
  .refine(sendOffOnWork, { message: "Only a work step sends off.", path: ["send_off_s"] })
  .refine(recoveryKindOnTimeRecovery, {
    message: "recovery_kind belongs to a time-based recovery step.",
    path: ["recovery_kind"],
  })
  .refine(timeRecoveryHasKind, {
    message: "A time-based recovery step is stationary or active.",
    path: ["recovery_kind"],
  });

const blockObjectSchema = z
  .strictObject({
    repeat: z.number().int().min(1).max(30),
    steps: z.array(stepSchema).min(1).max(2).readonly(),
  })
  .readonly();

export type EnduranceBlock = z.infer<typeof blockObjectSchema>;

function warmupOrCooldownAlone(block: EnduranceBlock): boolean {
  const first = block.steps[0];

  if (first === undefined) return true;

  if (first.role !== "warmup" && first.role !== "cooldown") return true;

  return block.repeat === 1 && block.steps.length === 1;
}

function workThenRecovery(block: EnduranceBlock): boolean {
  const [first, second] = block.steps;

  if (first === undefined) return true;

  if (first.role === "warmup" || first.role === "cooldown") return true;

  if (first.role === "recovery") return false;

  return second === undefined || second.role === "recovery";
}

const blockSchema = blockObjectSchema
  .refine(warmupOrCooldownAlone, { message: "Warmup and cooldown run once and stand alone." })
  .refine(workThenRecovery, { message: "A block is warmup, work with recovery, or cooldown." });

const blocksSchema = z.array(blockSchema).min(1).max(30).readonly();

const recipeUnion = z.union([
  z
    .strictObject({ version: z.literal(1), discipline: z.literal("run"), blocks: blocksSchema })
    .readonly(),
  z
    .strictObject({ version: z.literal(1), discipline: z.literal("bike"), blocks: blocksSchema })
    .readonly(),
  z
    .strictObject({
      version: z.literal(1),
      discipline: z.literal("swim"),
      pool_length_m: poolLengthSchema,
      blocks: blocksSchema,
    })
    .readonly(),
]);

export type EnduranceRecipe = z.infer<typeof recipeUnion>;

function headRole(block: EnduranceBlock): EnduranceStep["role"] | undefined {
  return block.steps[0]?.role;
}

function warmupFirst(recipe: EnduranceRecipe): boolean {
  return recipe.blocks.every((block, index) => headRole(block) !== "warmup" || index === 0);
}

function cooldownLast(recipe: EnduranceRecipe): boolean {
  return recipe.blocks.every(
    (block, index) => headRole(block) !== "cooldown" || index === recipe.blocks.length - 1,
  );
}

function countBlocks(recipe: EnduranceRecipe, role: EnduranceStep["role"]): number {
  let count = 0;

  for (const block of recipe.blocks) {
    if (headRole(block) === role) count += 1;
  }

  return count;
}

function oneWarmup(recipe: EnduranceRecipe): boolean {
  return countBlocks(recipe, "warmup") <= 1;
}

function oneCooldown(recipe: EnduranceRecipe): boolean {
  return countBlocks(recipe, "cooldown") <= 1;
}

function hasWork(recipe: EnduranceRecipe): boolean {
  return countBlocks(recipe, "work") >= 1;
}

function allSteps(recipe: EnduranceRecipe): readonly EnduranceStep[] {
  return recipe.blocks.flatMap((block) => block.steps);
}

function bikeRunsOnTime(recipe: EnduranceRecipe): boolean {
  return (
    recipe.discipline !== "bike" || allSteps(recipe).every((step) => step.distance_m === undefined)
  );
}

function distanceHasPace(recipe: EnduranceRecipe): boolean {
  if (recipe.discipline === "bike") return true;

  const pace = recipe.discipline === "run" ? "pace_km" : "pace_100m";

  return allSteps(recipe).every(
    (step) => step.distance_m === undefined || step.target?.kind === pace,
  );
}

function wholePoolLengths(recipe: EnduranceRecipe): boolean {
  if (recipe.discipline !== "swim") return true;

  return allSteps(recipe).every(
    (step) => step.distance_m === undefined || step.distance_m % recipe.pool_length_m === 0,
  );
}

function paceOnItsDiscipline(recipe: EnduranceRecipe): boolean {
  return allSteps(recipe).every((step) => {
    const kind = step.target?.kind;

    if (kind === "pace_km") return recipe.discipline === "run";

    if (kind === "pace_100m") return recipe.discipline === "swim";

    if (kind === "ftp_pct") return recipe.discipline === "bike";

    return true;
  });
}

function sendOffRules(recipe: EnduranceRecipe): boolean {
  for (const block of recipe.blocks) {
    const hasRecovery = block.steps.some((step) => step.role === "recovery");

    for (const step of block.steps) {
      if (step.send_off_s === undefined) continue;

      if (recipe.discipline !== "swim" || hasRecovery) return false;
    }
  }

  return true;
}

/**
 * A version 1 endurance recipe: warmup, work blocks with optional recovery, cooldown. The schema
 * is the boundary; the calculation in src/domain/endurance-recipe.ts trusts its output.
 */
export const enduranceRecipeSchema = recipeUnion
  .refine(warmupFirst, { message: "Warmup comes first." })
  .refine(cooldownLast, { message: "Cooldown comes last." })
  .refine(oneWarmup, { message: "At most one warmup." })
  .refine(oneCooldown, { message: "At most one cooldown." })
  .refine(hasWork, { message: "At least one work block." })
  .refine(bikeRunsOnTime, { message: "Bike runs on time." })
  .refine(distanceHasPace, { message: "Distance needs its pace." })
  .refine(wholePoolLengths, { message: "Whole pool lengths." })
  .refine(paceOnItsDiscipline, { message: "Pace and FTP belong to their discipline." })
  .refine(sendOffRules, { message: "Send-off is swimming, alone in its block." });

export type EnduranceDiscipline = EnduranceRecipe["discipline"];
