import { Hono } from "hono";
import { findSession } from "../db/sessions";
import type { NewPlanSet } from "../db/plans";
import type { NewTemplateExercise } from "../db/templates";
import type { Interval } from "../domain/set-kind";
import { WARMUP_REST_SECONDS } from "../domain/warmups";
import { findTemplate, insertTemplate } from "../db/templates";
import { errorBody, validationError } from "../http";
import { zodIssues } from "../schemas";
import { templateFromSessionSchema } from "../template-schemas";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

const SESSION_REST_SECONDS = 120;

type LoggedSet = Interval & {
  readonly reps: number;
  readonly weight_kg: number;
  readonly warmup: boolean;
};

type LoggedEntry = {
  readonly exercise_id: string;
  readonly notes: string | null;
  readonly superset: number | null;
  readonly warmup_sets: readonly LoggedSet[];
  readonly sets: readonly LoggedSet[];
};

/**
 * A strength set keeps reps and weight; a cardio set keeps its interval and, like a cardio plan
 * target, has no weight. A time set keeps its hold and a plate it was held with.
 */
function templateSet(set: LoggedSet): NewPlanSet {
  const interval = set.duration_s !== null;

  return {
    reps: set.reps,
    weight_kg: !interval || set.weight_kg > 0 ? set.weight_kg : null,
    rest_seconds: set.warmup ? WARMUP_REST_SECONDS : SESSION_REST_SECONDS,
    duration_s: set.duration_s,
    distance_m: set.distance_m,
    level: set.level,
    warmup: set.warmup,
  };
}

/**
 * Each logged exercise in order, one template set per logged set, warm-ups included. An exercise
 * without a work set is left out: a template exercise needs at least one.
 */
export function sessionExercises(entries: readonly LoggedEntry[]): NewTemplateExercise[] {
  const exercises: NewTemplateExercise[] = [];

  for (const entry of entries) {
    if (entry.sets.length === 0) continue;

    exercises.push({
      exercise_id: entry.exercise_id,
      notes: entry.notes,
      superset: entry.superset,
      warmup_sets: entry.warmup_sets.map(templateSet),
      sets: entry.sets.map(templateSet),
    });
  }

  return exercises;
}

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
