import { z } from "zod";
import type { Locale } from "../domain/locale";
import { argumentObject, coachTools } from "../mcp/ai-tools";
import type { ToolContext } from "../mcp/tool-kit";
import type { Action } from "./ai-schema";
import { describe } from "./ai-summary";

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

const scalar = z.union([z.string(), z.number(), z.boolean(), z.null()]);
const list = z.array(z.json());

/** One part per argument: scalars as is, lists as their length, objects elided. */
function argumentParts(text: string): readonly string[] {
  const parts: string[] = [];

  for (const [key, value] of Object.entries(argumentObject(text) ?? {})) {
    const plain = scalar.safeParse(value);
    const items = list.safeParse(value);

    if (plain.success) parts.push(`${key}: ${String(plain.data)}`);
    else parts.push(items.success ? `${key}: ${items.data.length}` : `${key}: …`);
  }

  return parts;
}

/** The card summary of a generic tool action; null when the tool or its arguments are refused. */
export async function describeTool(ctx: ToolContext, a: Extract<Action, { kind: "tool" }>) {
  const spec = coachTools(ctx).get(a.name);

  if (!spec || spec.readOnly) return null;
  const valid = await spec.check(a.input);

  if (!valid) return null;
  const title = toolTitle(spec.name, spec.title, ctx.locale);

  return {
    run: null,
    summary: [title, ...argumentParts(a.input)].join(" · ").slice(0, 400),
  };
}

/** What a confirmation card shows for any action, with the run revision it was checked against. */
export function preview(ctx: ToolContext, a: Action) {
  return a.kind === "tool" ? describeTool(ctx, a) : describe(ctx, a);
}
