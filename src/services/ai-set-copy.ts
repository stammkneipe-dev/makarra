import type { NewPlanSet } from "../db/plans";
import type { Locale } from "../domain/locale";

export function kg(weight: number, locale: Locale): string {
  return `${weight.toLocaleString(locale, { maximumFractionDigits: 20 })} kg`;
}

export function rest(seconds: number, locale: Locale): string {
  const label = {
    en: "rest",
    de: "Pause",
    es: "de descanso",
    pt: "de descanso",
    uk: "відпочинку",
    ar: "راحة",
  };

  return `${seconds} s ${label[locale]}`;
}

function target(set: NewPlanSet, locale: Locale): string {
  const amount = set.duration_s === null ? String(set.reps) : `${set.duration_s} s`;
  const parts = [amount];

  if (set.weight_kg !== null) parts.push(kg(set.weight_kg, locale));

  if (set.distance_m !== null) parts.push(`${set.distance_m} m`);

  if (set.level !== null) {
    const level = {
      en: "Level",
      de: "Stufe",
      es: "Nivel",
      pt: "Nível",
      uk: "Рівень",
      ar: "المستوى",
    };

    parts.push(`${level[locale]} ${set.level}`);
  }

  if (set.rest_seconds !== undefined) parts.push(rest(set.rest_seconds, locale));

  return parts.join(" · ");
}

export function targets(sets: readonly NewPlanSet[], locale: Locale): string {
  const parts = sets.map((set) => target(set, locale));

  return new Set(parts).size === 1 ? `${parts.length} × ${parts[0]}` : parts.join(" / ");
}

/** The fields a set from planExerciseCreate may carry; all but the amount are optional. */
export type PlannedSet = {
  readonly reps?: number | undefined;
  readonly duration_s?: number | undefined;
  readonly weight_kg?: number | null | undefined;
  readonly rest_seconds?: number | undefined;
  readonly distance_m?: number | null | undefined;
  readonly level?: number | null | undefined;
};

/** The same shape as targets, for the create sets of a proposed plan or series change. */
export function plannedSets(sets: readonly PlannedSet[], locale: Locale): string {
  const parts = sets.map((set) => {
    const amount = set.duration_s === undefined ? String(set.reps ?? 0) : `${set.duration_s} s`;

    const list = [amount];

    if (set.weight_kg !== undefined && set.weight_kg !== null) list.push(kg(set.weight_kg, locale));

    if (set.distance_m !== undefined && set.distance_m !== null) list.push(`${set.distance_m} m`);

    if (set.level !== undefined && set.level !== null) list.push(`Level ${set.level}`);

    if (set.rest_seconds !== undefined) list.push(rest(set.rest_seconds, locale));

    return list.join(" · ");
  });

  return new Set(parts).size === 1 ? `${parts.length} × ${parts[0]}` : parts.join(" / ");
}

export function warmupLabel(locale: Locale): string {
  const label = {
    en: "Warm-up",
    de: "Aufwärmen",
    es: "Calentamiento",
    pt: "Aquecimento",
    uk: "Розминка",
    ar: "إحماء",
  };

  return label[locale];
}
