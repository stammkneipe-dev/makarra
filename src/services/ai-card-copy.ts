import { localizedExercise } from "../db/exercise-translations";
import { findExercise } from "../db/exercises";
import type { NewPlan, NewPlanSet } from "../db/plans";
import type { Locale } from "../domain/locale";
import { planBody } from "../mcp/plan-tools";
import type { ToolContext } from "../mcp/tool-kit";
import type { Session, Weekday } from "../types";
import type { PlanScope } from "./ai-schema";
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

/** One string per supported language, in the order de, en, es, pt, uk, ar. */
function words(
  de: string,
  en: string,
  es: string,
  pt: string,
  uk: string,
  ar: string,
): Readonly<Record<Locale, string>> {
  return { de, en, es, pt, uk, ar };
}

const LABELS: Readonly<Record<PlanScope, Readonly<Record<Locale, string>>>> = {
  unit: words(
    "Nur diese Einheit",
    "Only this workout",
    "Solo esta sesión",
    "Só este treino",
    "Лише це тренування",
    "هذه الحصة فقط",
  ),
  week: words(
    "Nur diese Woche",
    "Only this week",
    "Solo esta semana",
    "Só esta semana",
    "Лише цей тиждень",
    "هذا الأسبوع فقط",
  ),
  permanent: words("Dauerhaft", "Permanent", "Permanente", "Permanente", "Постійно", "دائمًا"),
};

/**
 * The localized label of a change's reach. `unit` is one workout, `week` only its week, and
 * `permanent` every future match of the series.
 */
export function scopeLabel(scope: PlanScope, locale: Locale): string {
  return LABELS[scope][locale];
}

const STARTED = words("Gestartet", "Started", "Iniciada", "Iniciado", "Розпочато", "بدأت");

/** "Started" only for a unit whose server started_at is set, never inferred from a title. */
export function startedLabel(locale: Locale): string {
  return STARTED[locale];
}

/** The part of a series preview a card shows; the full preview fits. */
export type SeriesSummaryInput = {
  readonly entries: readonly {
    readonly action: "move" | "edit" | "skip" | "keep";
    readonly from_on: string;
    readonly to_on: string;
    readonly reason?: string;
  }[];
  readonly conflicts: readonly { readonly target_on: string }[];
  readonly summary: {
    readonly move: number;
    readonly edit: number;
    readonly skip: number;
    readonly keep: number;
    readonly create: number;
  };
};

const COUNT_WORDS = {
  move: words("verschoben", "moved", "movidas", "movidos", "переміщено", "منقولة"),
  edit: words("angepasst", "edited", "editadas", "editados", "змінено", "معدّلة"),
  skip: words("übersprungen", "skipped", "omitidas", "omitidos", "пропущено", "تم تخطيها"),
  create: words("neu", "new", "nuevas", "novos", "нові", "جديدة"),
  keep: words("behalten", "kept", "conservadas", "mantidos", "залишено", "محفوظة"),
  conflict: words("Konflikt", "conflict", "conflicto", "conflito", "конфлікт", "تعارض"),
} satisfies Record<string, Readonly<Record<Locale, string>>>;

/** Series card summary; the scope always comes first, so a week never reads as permanent. */
export function seriesSummary(
  preview: SeriesSummaryInput,
  weekStart: string | undefined,
  locale: Locale,
): string {
  const scope =
    weekStart === undefined
      ? scopeLabel("permanent", locale)
      : `${scopeLabel("week", locale)} · ${calendarDate(weekStart, locale)}`;

  const moved = preview.entries
    .flatMap((entry) =>
      entry.action === "move"
        ? [`${calendarDate(entry.from_on, locale)} → ${calendarDate(entry.to_on, locale)}`]
        : [],
    )
    .slice(0, 3);

  const counts: readonly (readonly [number, string])[] = [
    [preview.summary.move, COUNT_WORDS.move[locale]],
    [preview.summary.edit, COUNT_WORDS.edit[locale]],
    [preview.summary.skip, COUNT_WORDS.skip[locale]],
    [preview.summary.create, COUNT_WORDS.create[locale]],
    [preview.summary.keep, COUNT_WORDS.keep[locale]],
    [preview.conflicts.length, COUNT_WORDS.conflict[locale]],
    [preview.entries.filter((entry) => entry.reason === "started").length, startedLabel(locale)],
  ];

  const parts = [scope, ...moved];

  for (const [count, word] of counts) if (count > 0) parts.push(`${count} ${word}`);

  return parts.join(" · ");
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
