import type { Tier } from "../types";

/** Order of the tiers (ADR-018): every tier includes the ones below it. */
const RANK: Readonly<Record<Tier, number>> = { none: 0, plus: 1, premium: 2, vip: 3 };

/** Whether `tier` unlocks what `required` unlocks. */
export function tierCovers(tier: Tier, required: Exclude<Tier, "none">): boolean {
  return RANK[tier] >= RANK[required];
}
