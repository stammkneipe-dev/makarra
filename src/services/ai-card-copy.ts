import { localizedExercise } from "../db/exercise-translations";
import { findExercise } from "../db/exercises";
import type { NewPlan, NewPlanSet } from "../db/plans";
import type { Locale } from "../domain/locale";
import { planBody } from "../mcp/plan-tools";
import type { ToolContext } from "../mcp/tool-kit";
import type { Session, Weekday } from "../types";
import { preparePlan } from "./plans";

export function calendarDate(date: string, locale: Locale): string {
  return new Intl.DateTimeFormat(locale, {
    weekday: "short",
    day: "numeric",
    month: "short",
    year: "numeric",
    timeZone: "UTC",
  }).format(new Date(date));
}

export function sessionName(type: Session["type"], locale: Locale): string {
  const sports = {
    strength: {
      en: "Strength",
      de: "Krafttraining",
      es: "Fuerza",
      pt: "Força",
      uk: "Силове тренування",
      ar: "تمارين القوة",
    },
    swim: {
      en: "Swim",
      de: "Schwimmen",
      es: "Natación",
      pt: "Natação",
      uk: "Плавання",
      ar: "السباحة",
    },
    bike: {
      en: "Ride",
      de: "Radfahren",
      es: "Ciclismo",
      pt: "Ciclismo",
      uk: "Велотренування",
      ar: "ركوب الدراجة",
    },
  };

  return sports[type][locale];
}

export function trainingDays(days: readonly Weekday[], locale: Locale): string {
  const flexible = {
    en: "Flexible days",
    de: "Flexible Tage",
    es: "Días flexibles",
    pt: "Dias flexíveis",
    uk: "Гнучкий графік",
    ar: "أيام مرنة",
  };

  if (days.length === 0) return flexible[locale];
  const formatter = new Intl.DateTimeFormat(locale, { weekday: "long", timeZone: "UTC" });
  // 1 January 2024 was a Monday, matching ISO weekday 1.
  const names = days.map((day) => formatter.format(Date.UTC(2024, 0, day)));

  return new Intl.ListFormat(locale).format(names);
}

export function weekly(count: number, locale: Locale): string {
  const period = {
    en: "per week",
    de: "pro Woche",
    es: "por semana",
    pt: "por semana",
    uk: "на тиждень",
    ar: "أسبوعيًا",
  };

  return `${count}× ${period[locale]}`;
}

export function kg(weight: number, locale: Locale): string {
  return `${weight.toLocaleString(locale, { maximumFractionDigits: 20 })} kg`;
}

function rest(seconds: number, locale: Locale): string {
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

function targets(sets: readonly NewPlanSet[], locale: Locale): string {
  const parts = sets.map((set) => target(set, locale));

  return new Set(parts).size === 1 ? `${parts.length} × ${parts[0]}` : parts.join(" / ");
}

/**
 * How far a plan change reaches: one dated workout, only its week, or every future match of the
 * series. A single workout never gets the series scopes.
 */
export const PLAN_SCOPES = ["unit", "week", "permanent"] as const;

export type PlanScope = (typeof PLAN_SCOPES)[number];

const LABELS: Readonly<Record<PlanScope, Readonly<Record<Locale, string>>>> = {
  unit: {
    de: "Nur diese Einheit",
    en: "Only this workout",
    es: "Solo esta sesión",
    pt: "Só este treino",
    uk: "Лише це тренування",
    ar: "هذه الحصة فقط",
  },
  week: {
    de: "Nur diese Woche",
    en: "Only this week",
    es: "Solo esta semana",
    pt: "Só esta semana",
    uk: "Лише цей тиждень",
    ar: "هذا الأسبوع فقط",
  },
  permanent: {
    de: "Dauerhaft",
    en: "Permanent",
    es: "Permanente",
    pt: "Permanente",
    uk: "Постійно",
    ar: "دائمًا",
  },
};

/** Spellings a tool argument may use for the same reach. */
const SYNONYMS = new Map<string, PlanScope>([
  ["once", "unit"],
  ["one", "unit"],
  ["single", "unit"],
  ["unit", "unit"],
  ["this_unit", "unit"],
  ["week", "week"],
  ["weekly", "week"],
  ["this_week", "week"],
  ["always", "permanent"],
  ["future", "permanent"],
  ["permanent", "permanent"],
  ["series", "permanent"],
]);

/** The scope a tool argument names, or undefined for anything else. */
export function parseScope(value: string): PlanScope | undefined {
  return SYNONYMS.get(value.trim().toLowerCase());
}

export function scopeLabel(scope: PlanScope, locale: Locale): string {
  return LABELS[scope][locale];
}

export async function cardExercise(ctx: ToolContext, id: string) {
  const row = await findExercise(ctx.db, id, ctx.userId);

  return row ? localizedExercise(ctx.db, row, ctx.locale) : null;
}

export async function toolPlan(ctx: ToolContext, input: Parameters<typeof planBody>[1]) {
  const built = await planBody(ctx, input);

  if (!built.ok) return null;
  const result = await preparePlan(ctx.db, built.body, ctx.userId);

  return result.ok ? planSummary(ctx, result.plan) : null;
}

/** Custom days and template-based MCP plans both show the targets we actually checked. */
export async function planSummary(ctx: ToolContext, plan: NewPlan): Promise<string | null> {
  const { locale } = ctx;

  const warmup = {
    en: "Warm-up",
    de: "Aufwärmen",
    es: "Calentamiento",
    pt: "Aquecimento",
    uk: "Розминка",
    ar: "إحماء",
  };

  const lines = await Promise.all(
    plan.exercises.map(async (item) => {
      const exercise = await cardExercise(ctx, item.exercise_id);

      if (!exercise || exercise.archived_at !== null) return null;

      const prep =
        item.warmup_sets.length === 0
          ? ""
          : `${warmup[locale]} ${targets(item.warmup_sets, locale)} → `;

      return `${exercise.display_name}: ${prep}${targets(item.sets, locale)}`;
    }),
  );

  if (lines.includes(null)) return null;
  const heading = `${calendarDate(plan.plannedOn, locale)} · ${plan.title}`;

  return [heading, ...lines, plan.notes].join("\n").trim();
}
