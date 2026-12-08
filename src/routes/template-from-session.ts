import { Hono } from "hono";
import { findSession } from "../db/sessions";
import { findTemplate, insertTemplate } from "../db/templates";
import { errorBody, validationError } from "../http";
import { zodIssues } from "../schemas";
import { templateFromSessionSchema } from "../template-schemas";
import type { TrainingEnv } from "./training-support";
import { sessionExercises } from "../services/templates";
import { notFound } from "./training-support";

export function templateFromSessionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/sessions/:id/template", async (c) => {
    const userId = c.get("userId");
    const session = await findSession(c.env.DB, c.req.param("id"), userId, c.get("locale"));

    if (session === undefined) return c.json(notFound("session"), 404);

    if (session.type !== "strength")
      return c.json(
        errorBody("conflict", "A " + session.type + " session cannot become a template."),
        409,
      );

    const body = templateFromSessionSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid template.", zodIssues(body.error.issues)), 400);

    const exercises = sessionExercises(session.exercises);

    if (exercises.length === 0) {
      const message = "The session has no logged sets.";

      return c.json(validationError(message, [{ path: "exercises", message }]), 400);
    }

    const id = crypto.randomUUID();

    await insertTemplate(c.env.DB, {
      id,
      userId,
      clientRequestId: null,
      title: body.data.title,
      notes: null,
      weekdays: [],
      weights: "progressive",
      paused: false,
      exercises,
      nowIso: new Date().toISOString(),
    });

    return c.json(await findTemplate(c.env.DB, id, userId, c.get("locale")), 201);
  });

  return app;
}
