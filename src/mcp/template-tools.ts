import { z } from "zod";
import { findSession } from "../db/sessions";
import type { NewTemplateExercise } from "../db/templates";
import {
  findTemplate,
  findTemplateByRequest,
  insertTemplate,
  listTemplates,
} from "../db/templates";
import { templateCreateSchema } from "../template-schemas";
import { prepareTemplateExercises } from "../services/template-support";
import { isActiveRoutine, newTemplate, planRoutine, sessionExercises } from "../services/templates";
import type { Template } from "../types";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { plural, READ_ONLY, toolError, toolResult, WRITE } from "./tool-kit";

const createInput = templateCreateSchema
  .unwrap()
  .partial({ exercises: true })
  .extend({
    session_id: z
      .string()
      .min(1)
      .max(80)
      .optional()
      .describe("Instead of exercises: copy a logged strength session, one target per logged set"),
  });

type CreateInput = z.infer<typeof createInput>;

type Exercises =
  | { readonly ok: true; readonly exercises: readonly NewTemplateExercise[] }
  | { readonly ok: false; readonly code: string; readonly message: string };

/** Same checks as POST /api/templates and POST /api/sessions/:id/template. */
async function templateExercises(
  context: ToolContext,
  input: Readonly<CreateInput>,
): Promise<Exercises> {
  if ((input.session_id === undefined) === (input.exercises === undefined))
    return { ok: false, code: "validation", message: "Give either session_id or exercises." };

  if (input.exercises !== undefined) {
    const prepared = await prepareTemplateExercises(context.db, input.exercises, context.userId);

    return prepared.ok
      ? prepared
      : { ok: false, code: prepared.body.error.code, message: prepared.body.error.message };
  }

  const session = await findSession(
    context.db,
    input.session_id ?? "",
    context.userId,
    context.locale,
  );

  if (session === undefined) return { ok: false, code: "not_found", message: "No such session." };

  if (session.type !== "strength")
    return {
      ok: false,
      code: "conflict",
      message: "A " + session.type + " session cannot become a template.",
    };

  const exercises = sessionExercises(session.exercises);

  if (exercises.length === 0)
    return { ok: false, code: "validation", message: "The session has no logged sets." };

  return { ok: true, exercises };
}

async function createTemplate(context: ToolContext, input: Readonly<CreateInput>) {
  const requestId = input.client_request_id;

  const replay =
    requestId === undefined
      ? undefined
      : await findTemplateByRequest(context.db, requestId, context.userId, context.locale);

  if (replay !== undefined) return toolResult("Template already exists.", { ...replay });

  const prepared = await templateExercises(context, input);

  if (!prepared.ok) return toolError(prepared.code, prepared.message);

  const draft = newTemplate({ ...input, exercises: [] }, prepared.exercises, context.userId);

  await insertTemplate(context.db, draft);

  const template = await findTemplate(context.db, draft.id, context.userId, context.locale);

  await planRoutine(
    context.db,
    isActiveRoutine(template),
    context.userId,
    context.clock,
    context.locale,
  );

  return toolResult("Template " + draft.title + " created.", { ...template });
}

/** The fields a template summary reads; the full Template fits. */
type TemplateSummaryInput = {
  readonly id: string;
  readonly title: string;
  readonly weekdays: Template["weekdays"];
  readonly weights: Template["weights"];
  readonly paused: boolean;
  readonly exercises: readonly { readonly sets: readonly unknown[] }[];
};

type TemplateSummary = {
  id: string;
  title: string;
  weekdays: Template["weekdays"];
  weights: Template["weights"];
  paused: boolean;
  exercise_count: number;
  set_count: number;
};

function templateSummary(template: TemplateSummaryInput): TemplateSummary {
  let sets = 0;

  for (const exercise of template.exercises) sets += exercise.sets.length;

  return {
    id: template.id,
    title: template.title,
    weekdays: template.weekdays,
    weights: template.weights,
    paused: template.paused,
    exercise_count: template.exercises.length,
    set_count: sets,
  };
}

function templateToolsOf(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "list_templates",
    title: "List templates",
    description:
      "Reusable workouts as summaries: title, weekdays, weights, and exercise count. detail: true " +
      "adds exercises and sets. A template with weekdays (ISO, 1 is Monday) and not paused is a " +
      "routine that plans itself for the next 7 days (Europe/Berlin).",
    annotations: READ_ONLY,
    input: z.strictObject({
      detail: z.boolean().default(false).describe("Include exercises and sets"),
    }),
    run: async (input) => {
      const templates = await listTemplates(context.db, context.userId, context.locale);

      return toolResult(plural(templates.length, "template", "templates") + ".", {
        templates: input.detail
          ? templates
          : templates.map((template: TemplateSummaryInput) => templateSummary(template)),
      });
    },
  });

  registry.add({
    name: "create_template",
    title: "Create a template",
    description:
      "Creates a reusable workout from an exercise list (sets like create_plan) or a logged " +
      "strength session (session_id). weekdays makes it a routine; weights progressive takes " +
      "each exercise's last weight.",
    annotations: WRITE,
    input: createInput,
    run: (input) => createTemplate(context, input),
  });
}

export const templateTools: readonly ToolRegistration[] = [templateToolsOf];
