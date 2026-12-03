import { Hono } from "hono";
import { findSession } from "../db/sessions";
import type { NewTemplateExercise } from "../db/templates";
import type { Interval } from "../domain/set-kind";
import { findTemplate, insertTemplate } from "../db/templates";
import { errorBody, validationError } from "../http";
import { zodIssues } from "../schemas";
import { templateFromSessionSchema } from "../template-schemas";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

const SESSION_REST_SECONDS = 120;

type LoggedEntry = {
  readonly exercise_id: string;
  readonly notes: string | null;
  readonly sets: readonly (Interval & { readonly reps: number; readonly weight_kg: number })[];
};

/**
 * Each logged exercise in order, one template set per logged set. A strength set keeps reps and
 * weight; a cardio set keeps its interval and, like a cardio plan target, has no weight.
 */
export function sessionExercises(entries: readonly LoggedEntry[]): NewTemplateExercise[] {
  const exercises: NewTemplateExercise[] = [];

  for (const entry of entries) {
    if (entry.sets.length === 0) continue;

    exercises.push({
      exercise_id: entry.exercise_id,
      notes: entry.notes,
      sets: entry.sets.map((set) => ({
        reps: set.reps,
        weight_kg: set.duration_s === null ? set.weight_kg : null,
        rest_seconds: SESSION_REST_SECONDS,
        duration_s: set.duration_s,
        distance_m: set.distance_m,
        level: set.level,
      })),
    });
  }

  return exercises;
}

export function templateFromSessionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/sessions/:id/template", async (c) => {
    const userId = c.get("userId");
    const session = await findSession(c.env.DB, c.req.param("id"), userId);

    if (session === undefined) return c.json(notFound("session"), 404);

    if (session.type === "bike")
      return c.json(errorBody("conflict", "A bike session cannot become a template."), 409);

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

    return c.json(await findTemplate(c.env.DB, id, userId), 201);
  });

  return app;
}
