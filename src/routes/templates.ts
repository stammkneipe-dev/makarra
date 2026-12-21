import { Hono } from "hono";
import {
  deleteTemplate,
  findTemplate,
  findTemplateByRequest,
  insertTemplate,
  listTemplates,
  updateTemplate,
} from "../db/templates";
import { validationError } from "../http";
import { zodIssues } from "../schemas";
import { templateCreateSchema, templatePatchSchema } from "../template-schemas";
import { templateFromSessionRoutes } from "./template-from-session";
import { requireUser, type TrainingEnv, type Clock } from "./training-support";
import { carryOver, prepareTemplateExercises } from "../services/template-support";
import { isActiveRoutine, newTemplate, planRoutine } from "../services/templates";
import { notFound } from "./training-support";

export function templateRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.use("/api/sessions/:id/template", requireUser);
  app.route("/", templateFromSessionRoutes());
  app.route("/", templateListRoutes());
  app.route("/", templateCreateRoutes(clock));
  app.route("/", templateItemRoutes());
  app.route("/", templatePatchRoutes(clock));

  return app;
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

    await planRoutine(c.env.DB, isActiveRoutine(template), userId, clock, c.get("locale"));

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

    await planRoutine(c.env.DB, isActiveRoutine(updated), userId, clock, c.get("locale"));

    return c.json(updated);
  });

  return app;
}
