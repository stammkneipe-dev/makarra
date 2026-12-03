/** Rest after a warm-up set when the client sends none; lighter sets need less (ADR-009). */
export const WARMUP_REST_SECONDS = 60;

/** A work set counts for every statistic; a warm-up set counts for none. */
export function isWorkSet(set: Readonly<{ warmup: boolean }>): boolean {
  return !set.warmup;
}

export type SplitSets<S> = { warmup_sets: S[]; sets: S[] };

/** Splits stored sets, already in set_number order, into warm-ups and work sets. */
export function splitSets<S extends Readonly<{ warmup: boolean }>>(
  sets: readonly S[],
): SplitSets<S> {
  return {
    warmup_sets: sets.filter((set) => !isWorkSet(set)),
    sets: sets.filter((set) => isWorkSet(set)),
  };
}
