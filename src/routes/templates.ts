import { Hono } from "hono";
import type { z } from "zod";
import { generateRoutinePlans } from "../db/routines";
import type { NewTemplate, NewTemplateExercise } from "../db/templates";
import {
  deleteTemplate,
  findTemplate,
  findTemplateByRequest,
  insertTemplate,
  listTemplates,
  updateTemplate,
} from "../db/templates";
import { berlinToday } from "../domain/dates";
import { validationError } from "../http";
import { zodIssues } from "../schemas";
import { templateCreateSchema, templatePatchSchema } from "../template-schemas";
import type { Clock, TrainingEnv } from "./training-support";
import { carryOver, prepareTemplateExercises } from "./template-support";
import { notFound } from "./training-support";

type TemplateCreate = z.infer<typeof templateCreateSchema>;

export function templateRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", templateListRoutes());
  app.route("/", templateCreateRoutes(clock));
  app.route("/", templateItemRoutes());
  app.route("/", templatePatchRoutes(clock));

  return app;
}

/** A routine plans itself right away, so the next days show up without waiting for the cron. */
export async function planRoutine(
  db: Readonly<D1Database>,
  isRoutine: boolean,
  userId: string,
  clock: Clock,
): Promise<void> {
  if (!isRoutine) return;

  const now = clock();

  await generateRoutinePlans(db, userId, berlinToday(now), new Date(now).toISOString());
}

export function isActiveRoutine(
  template: { readonly paused: boolean; readonly weekdays: readonly number[] } | undefined,
): boolean {
  return template !== undefined && !template.paused && template.weekdays.length > 0;
}

export function newTemplate(
  body: Readonly<TemplateCreate>,
  exercises: readonly NewTemplateExercise[],
  userId: string,
): NewTemplate {
  return {
    id: crypto.randomUUID(),
    userId,
    clientRequestId: body.client_request_id ?? null,
    title: body.title,
    notes: body.notes ?? null,
    weekdays: body.weekdays ?? [],
    weights: body.weights ?? "progressive",
    paused: body.paused ?? false,
    exercises,
    nowIso: new Date().toISOString(),
  };
}

function templateListRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/templates", async (c) =>
    c.json({ templates: await listTemplates(c.env.DB, c.get("userId"), c.get("locale")) }),
  );

  return app;
}

function templateCreateRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/templates", async (c) => {
    const userId = c.get("userId");
    const body = templateCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid template.", zodIssues(body.error.issues)), 400);

    const requestId = body.data.client_request_id;

    const replay =
      requestId === undefined
        ? undefined
        : await findTemplateByRequest(c.env.DB, requestId, userId, c.get("locale"));

    if (replay !== undefined) {
      c.header("X-Idempotent-Replay", "true");

      return c.json(replay, 200);
    }

    const prepared = await prepareTemplateExercises(c.env.DB, body.data.exercises, userId);

    if (!prepared.ok) return c.json(prepared.body, prepared.status);

    const draft = newTemplate(body.data, prepared.exercises, userId);
    await insertTemplate(c.env.DB, draft);

    const template = await findTemplate(c.env.DB, draft.id, userId, c.get("locale"));

    await planRoutine(c.env.DB, isActiveRoutine(template), userId, clock);

    return c.json(template, 201);
  });

  return app;
}

function templateItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/templates/:id", async (c) => {
    const template = await findTemplate(
      c.env.DB,
      c.req.param("id"),
      c.get("userId"),
      c.get("locale"),
    );

    return template === undefined ? c.json(notFound("template"), 404) : c.json(template);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/templates/:id", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");

    if ((await findTemplate(c.env.DB, id, userId, c.get("locale"))) === undefined)
      return c.json(notFound("template"), 404);

    await deleteTemplate(c.env.DB, id, userId);

    return c.json({ deleted: true, id });
  });

  return app;
}

function templatePatchRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/templates/:id", async (c) => {
    const userId = c.get("userId");
    const template = await findTemplate(c.env.DB, c.req.param("id"), userId, c.get("locale"));

    if (template === undefined) return c.json(notFound("template"), 404);

    const body = templatePatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid template patch.", zodIssues(body.error.issues)), 400);

    const patch = body.data;

    const prepared =
      patch.exercises === undefined
        ? undefined
        : await prepareTemplateExercises(
            c.env.DB,
            carryOver(template.exercises, patch.exercises),
            userId,
          );

    if (prepared !== undefined && !prepared.ok) return c.json(prepared.body, prepared.status);

    const fields = {
      title: patch.title ?? template.title,
      notes: patch.notes === undefined ? template.notes : patch.notes,
      weekdays: patch.weekdays ?? template.weekdays,
      weights: patch.weights ?? template.weights,
      paused: patch.paused ?? template.paused,
    };

    const exercises = prepared?.exercises;

    await updateTemplate(c.env.DB, template.id, fields, exercises, new Date().toISOString());

    const updated = await findTemplate(c.env.DB, template.id, userId, c.get("locale"));

    await planRoutine(c.env.DB, isActiveRoutine(updated), userId, clock);

    return c.json(updated);
  });

  return app;
}
