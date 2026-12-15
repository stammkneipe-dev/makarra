import type { ExerciseKind, ExerciseMeasure } from "../../exercise-types";
import { nameKey } from "../own-exercise";

/** The part of an exercises row an import maps against and plans sets for. */
export interface CatalogEntry {
  readonly id: string;
  readonly userId: string | null;
  readonly name: string;
  readonly nameDe: string | null;
  readonly kind: ExerciseKind;
  readonly measure: ExerciseMeasure;
}

/**
 * The catalog and own exercises with their name lookup. lookup tries the raw name as the export
 * writes it (Hevy's "Bench Press (Barbell)" only matches if the catalog spells it so), then nameKey,
 * which folds case, umlauts, accents, and punctuation.
 */
export interface CatalogIndex {
  readonly entries: readonly CatalogEntry[];
  lookup(name: string): CatalogEntry | undefined;
}

/** The name a user reads, German when the catalog has it. */
export function displayName(entry: Readonly<CatalogEntry>): string {
  return entry.nameDe ?? entry.name;
}

/**
 * One index for a file. A global catalog row wins a name it shares with an own exercise: own rows
 * are refused as duplicates of a catalog name anyway (ADR-013).
 */
export function catalogIndex(entries: readonly CatalogEntry[]): CatalogIndex {
  const exact = new Map<string, CatalogEntry>();
  const keyed = new Map<string, CatalogEntry>();

  const ordered = entries.toSorted(
    (left, right) => Number(left.userId !== null) - Number(right.userId !== null),
  );

  for (const entry of ordered) {
    for (const name of [entry.name, entry.nameDe ?? ""]) {
      const trimmed = name.trim();

      if (trimmed === "") continue;

      if (!exact.has(trimmed)) exact.set(trimmed, entry);

      const key = nameKey(trimmed);

      if (!keyed.has(key)) keyed.set(key, entry);
    }
  }

  return {
    entries,
    lookup: (name) => {
      const trimmed = name.trim();

      return trimmed === "" ? undefined : (exact.get(trimmed) ?? keyed.get(nameKey(trimmed)));
    },
  };
}

/** Exact catalog name first (English or German), then the normalized key. */
export function matchExercise(
  raw: string,
  index: Readonly<CatalogIndex>,
): CatalogEntry | undefined {
  return index.lookup(raw);
}

function tokensOf(name: string): readonly string[] {
  return nameKey(name)
    .split(" ")
    .filter((token) => token !== "");
}

function sharedTokens(left: readonly string[], right: readonly string[]): number {
  let shared = 0;

  for (const token of left) if (right.includes(token)) shared += 1;

  return shared;
}

/**
 * Closest catalog names for an unmatched source name, as a hint only: more shared words first,
 * then the shorter name, then alphabetical. Only names that share a word qualify.
 */
export function nameSuggestions(
  raw: string,
  index: Readonly<CatalogIndex>,
  limit = 5,
): readonly string[] {
  const tokens = tokensOf(raw);
  const best = new Map<string, number>();

  for (const entry of index.entries) {
    const name = displayName(entry);
    const shared = sharedTokens(tokens, tokensOf(entry.name + " " + (entry.nameDe ?? "")));

    if (shared > (best.get(name) ?? 0)) best.set(name, shared);
  }

  return [...best.keys()]
    .toSorted(
      (left, right) =>
        (best.get(right) ?? 0) - (best.get(left) ?? 0) ||
        left.length - right.length ||
        left.localeCompare(right),
    )
    .slice(0, limit);
}

/** Every name the datalist offers: English and German, without duplicates. */
export function catalogNames(index: Readonly<CatalogIndex>): readonly string[] {
  const names = new Set<string>();

  for (const entry of index.entries) {
    names.add(entry.name);

    if (entry.nameDe !== null && entry.nameDe.trim() !== "") names.add(entry.nameDe);
  }

  return [...names].toSorted((left, right) => left.localeCompare(right));
}
