import { z } from "zod";
import type { Locale } from "../domain/locale";
import { argumentObject, coachTools } from "../mcp/ai-tools";
import { createPlanInput } from "../mcp/plan-tools";
import type { ToolContext } from "../mcp/tool-kit";
import { bodyweightCreateSchema } from "../schemas";
import { weekdaysSchema } from "../template-schemas";
import { calendarDate, kg, scopeLabel, toolPlan, trainingDays, weekly } from "./ai-card-copy";
import { parseScope, type Action } from "./ai-schema";
import { describe, toolDetails } from "./ai-summary";

type Labels = Readonly<Record<Locale, string>>;

/** Short card labels for MCP write tools without their own card kind, per request locale. */
const LABELS = new Map<string, Labels>(
  Object.entries({
    log_bodyweight: {
      de: "Körpergewicht eintragen",
      en: "Log bodyweight",
      es: "Registrar peso corporal",
      pt: "Registrar peso corporal",
      uk: "Записати вагу тіла",
      ar: "تسجيل وزن الجسم",
    },
    log_strength_session: {
      de: "Krafttraining eintragen",
      en: "Log strength session",
      es: "Registrar sesión de fuerza",
      pt: "Registrar treino de força",
      uk: "Записати силове тренування",
      ar: "تسجيل تمرين قوة",
    },
    log_swim: {
      de: "Schwimmen eintragen",
      en: "Log swim",
      es: "Registrar natación",
      pt: "Registrar natação",
      uk: "Записати плавання",
      ar: "تسجيل سباحة",
    },
    update_profile: {
      de: "Profil ändern",
      en: "Update profile",
      es: "Actualizar perfil",
      pt: "Atualizar perfil",
      uk: "Оновити профіль",
      ar: "تحديث الملف الشخصي",
    },
    create_template: {
      de: "Vorlage anlegen",
      en: "Create template",
      es: "Crear plantilla",
      pt: "Criar modelo",
      uk: "Створити шаблон",
      ar: "إنشاء قالب",
    },
    create_program: {
      de: "Programm anlegen",
      en: "Create program",
      es: "Crear programa",
      pt: "Criar programa",
      uk: "Створити програму",
      ar: "إنشاء برنامج",
    },
    create_exercise: {
      de: "Übung anlegen",
      en: "Create exercise",
      es: "Crear ejercicio",
      pt: "Criar exercício",
      uk: "Створити вправу",
      ar: "إنشاء تمرين",
    },
    update_gym: {
      de: "Studio ändern",
      en: "Update gym",
      es: "Actualizar gimnasio",
      pt: "Atualizar academia",
      uk: "Оновити зал",
      ar: "تحديث النادي",
    },
    create_plan: {
      de: "Training planen",
      en: "Plan workout",
      es: "Planificar entrenamiento",
      pt: "Planejar treino",
      uk: "Запланувати тренування",
      ar: "تخطيط تمرين",
    },
  }),
);

/** The label for a tool card; the spec's English title for a tool added later without labels. */
export function toolTitle(name: string, fallback: string, locale: Locale): string {
  return LABELS.get(name)?.[locale] ?? fallback;
}

const fields = new Map<string, Labels>(
  Object.entries({
    exercises: {
      en: "Exercises",
      de: "Übungen",
      es: "Ejercicios",
      pt: "Exercícios",
      uk: "Вправи",
      ar: "التمارين",
    },
    workouts: {
      en: "Workouts",
      de: "Einheiten",
      es: "Sesiones",
      pt: "Treinos",
      uk: "Тренування",
      ar: "الحصص",
    },
    weeks: { en: "Weeks", de: "Wochen", es: "Semanas", pt: "Semanas", uk: "Тижні", ar: "الأسابيع" },
    equipment: {
      en: "Equipment",
      de: "Geräte",
      es: "Equipo",
      pt: "Equipamento",
      uk: "Обладнання",
      ar: "المعدات",
    },
    weights: { en: "Weights", de: "Gewichte", es: "Pesos", pt: "Pesos", uk: "Ваги", ar: "الأوزان" },
    exercise_allow: {
      en: "Show",
      de: "Einblenden",
      es: "Mostrar",
      pt: "Mostrar",
      uk: "Показати",
      ar: "إظهار",
    },
    exercise_deny: {
      en: "Hide",
      de: "Ausblenden",
      es: "Ocultar",
      pt: "Ocultar",
      uk: "Приховати",
      ar: "إخفاء",
    },
    pool_length_m: {
      en: "Pool",
      de: "Becken",
      es: "Piscina",
      pt: "Piscina",
      uk: "Басейн",
      ar: "المسبح",
    },
    height_cm: { en: "Height", de: "Größe", es: "Altura", pt: "Altura", uk: "Зріст", ar: "الطول" },
    bar_weight_kg: { en: "Bar", de: "Stange", es: "Barra", pt: "Barra", uk: "Гриф", ar: "القضيب" },
    enabled_plates_kg: {
      en: "Plates",
      de: "Scheiben",
      es: "Discos",
      pt: "Anilhas",
      uk: "Диски",
      ar: "الأقراص",
    },
    plate_colors: {
      en: "Plate colors",
      de: "Scheibenfarben",
      es: "Colores de discos",
      pt: "Cores das anilhas",
      uk: "Кольори дисків",
      ar: "ألوان الأقراص",
    },
    plan_id: {
      en: "Complete workout",
      de: "Training abschließen",
      es: "Completar sesión",
      pt: "Concluir treino",
      uk: "Завершити тренування",
      ar: "إنهاء التمرين",
    },
    paused: {
      en: "Paused",
      de: "Pausiert",
      es: "En pausa",
      pt: "Em pausa",
      uk: "На паузі",
      ar: "متوقف مؤقتًا",
    },
  }),
);

const scalar = z.union([z.number(), z.string()]);

const units = new Map([
  ["duration_min", "min"],
  ["distance_m", "m"],
  ["kcal", "kcal"],
]);

const dates: ReadonlySet<string> = new Set(["date", "from", "planned_on", "to"]);

/** Present units and named fields, never request IDs, schema keys or raw objects. */
function argumentParts(text: string, locale: Locale): readonly string[] {
  const parts: string[] = [];

  for (const [key, value] of Object.entries(argumentObject(text) ?? {})) {
    const label = fields.get(key === "equipment_detail" ? "equipment" : key)?.[locale];
    const unit = units.get(key);
    const scope = key === "scope" ? z.string().safeParse(value) : undefined;
    const scopeName = scope?.success === true ? parseScope(scope.data) : undefined;
    const date = dates.has(key) ? z.iso.date().safeParse(value) : undefined;

    if (scopeName !== undefined) parts.push(scopeLabel(scopeName, locale));
    else if (date?.success === true) parts.push(calendarDate(date.data, locale));
    else if (key === "performed_on") parts.push(calendarDate(z.iso.date().parse(value), locale));
    else if (key === "weekly_strength_target" || key === "sessions_per_week")
      parts.push(weekly(z.number().parse(value), locale));
    else if (key === "weekdays") parts.push(trainingDays(weekdaysSchema.parse(value), locale));
    else if (unit !== undefined && value !== null) parts.push(`${z.number().parse(value)} ${unit}`);
    else if (["title", "name", "display_name", "notes"].includes(key) && value !== null)
      parts.push(z.string().parse(value));
    else if (label !== undefined) {
      if (key === "plan_id" || key === "plate_colors") parts.push(label);
      else if (key === "bar_weight_kg")
        parts.push(`${label}: ${kg(z.number().parse(value), locale)}`);
      else if (key === "enabled_plates_kg") {
        const weights = z
          .array(z.number())
          .parse(value)
          .map((weight) => kg(weight, locale));

        parts.push(`${label}: ${weights.join(", ") || "–"}`);
      } else if (key === "height_cm" || key === "pool_length_m") {
        const size =
          value === null ? "–" : `${z.number().parse(value)} ${key === "height_cm" ? "cm" : "m"}`;

        parts.push(`${label}: ${size}`);
      } else if (key === "paused") parts.push(`${label}: ${value === true ? "✓" : "✗"}`);
      else if (value !== null)
        parts.push(`${label}: ${Array.isArray(value) ? value.length : scalar.parse(value)}`);
    }
  }

  return parts;
}

function details(ctx: ToolContext, name: string, input: string) {
  const { locale } = ctx;

  if (name === "log_bodyweight") {
    const entry = bodyweightCreateSchema.parse(argumentObject(input));
    const value = `${kg(entry.weight_kg, locale)} · ${calendarDate(entry.measured_on, locale)}`;

    return entry.notes === null || entry.notes === undefined ? value : `${value}\n${entry.notes}`;
  }

  if (name === "create_plan") return toolPlan(ctx, createPlanInput.parse(argumentObject(input)));

  return argumentParts(input, locale).join(" · ").slice(0, 400);
}

/** The card summary of a generic tool action; null when the tool or its arguments are refused. */
export async function describeTool(ctx: ToolContext, a: Extract<Action, { kind: "tool" }>) {
  const spec = coachTools(ctx).get(a.name);

  if (!spec || spec.readOnly) return null;
  const valid = await spec.check(a.input);

  if (!valid) return null;
  const args = argumentObject(a.input);
  const special = args === null ? null : await toolDetails(ctx, spec.name, args);

  if (special !== undefined) return special;
  const summary = await details(ctx, spec.name, a.input);

  if (summary === null) return null;

  return { run: null, summary: summary || toolTitle(spec.name, spec.title, ctx.locale) };
}

/** What a confirmation card shows for any action, with the run revision it was checked against. */
export function preview(ctx: ToolContext, a: Action) {
  return a.kind === "tool" ? describeTool(ctx, a) : describe(ctx, a);
}
