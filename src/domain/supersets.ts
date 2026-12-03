import type { AttachableKind } from "../types";

/** At most four exercises alternate in one superset; letters A–D fit the Live Activity (ADR-012). */
export const SUPERSET_MAX = 4;

export type Grouped = Readonly<{ superset: number | null; kind: AttachableKind }>;

type Issue = { readonly path: string; readonly message: string };

/**
 * Maximal runs of adjacent entries with the same non-null number, as entry indexes. A run of one
 * is no group, and two runs with the same number that are not adjacent are two runs.
 */
export function supersetRuns(entries: readonly Grouped[]): readonly (readonly number[])[] {
  const runs: number[][] = [];
  let current: number[] = [];

  for (const [index, entry] of entries.entries()) {
    const previous = entries[index - 1];

    const continues =
      entry.superset !== null && previous !== undefined && previous.superset === entry.superset;

    if (!continues) {
      if (current.length > 1) runs.push(current);
      current = [];
    }

    if (entry.superset !== null) current.push(index);
  }

  if (current.length > 1) runs.push(current);

  return runs;
}

/**
 * First issue at exercises.<n>.superset: a cardio entry with a number, or a run longer than
 * SUPERSET_MAX. A run of one and repeated numbers apart are allowed; they read as plain exercises.
 */
export function supersetIssue(entries: readonly Grouped[]): Issue | undefined {
  const cardio = entries.findIndex((entry) => entry.kind === "cardio" && entry.superset !== null);

  if (cardio !== -1)
    return {
      path: "exercises." + String(cardio) + ".superset",
      message: "Only strength exercises form a superset.",
    };

  const long = supersetRuns(entries).find((run) => run.length > SUPERSET_MAX);
  const index = long?.[SUPERSET_MAX];

  if (index === undefined) return undefined;

  return {
    path: "exercises." + String(index) + ".superset",
    message: "A superset has at most " + String(SUPERSET_MAX) + " exercises.",
  };
}
