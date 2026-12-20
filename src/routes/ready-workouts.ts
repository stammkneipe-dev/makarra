import { Hono } from "hono";
import { listReadyWorkouts, findReadyWorkout } from "../db/ready-workouts";
import { fittingItems } from "../domain/workout-catalog";
import { validationError } from "../http";
import { readyWorkoutPlanSchema, readyWorkoutQuerySchema } from "../ready-workout-schemas";
import { zodIssues } from "../schemas";
import { gymWorkouts } from "../services/gym-exercises";
import { planReadyWorkout } from "../services/ready-workouts";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

/** GET /api/ready-workouts[/:id] and POST /api/ready-workouts/:id/plan (ADR-037). */
export function readyWorkoutRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/ready-workouts", async (c) => {
    const query = readyWorkoutQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const workouts = await listReadyWorkouts(c.env.DB, c.get("locale"));

    const fitting = fittingItems(workouts, query.data.available);

    return c.json({
      ready_workouts: await gymWorkouts(c.env.DB, c.get("userId"), fitting, query.data.gym),
    });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/ready-workouts/:id", async (c) => {
    const workout = await findReadyWorkout(c.env.DB, c.req.param("id"), c.get("locale"));

    return workout === undefined ? c.json(notFound("ready workout"), 404) : c.json(workout);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/ready-workouts/:id/plan", async (c) => {
    const body = readyWorkoutPlanSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid plan.", zodIssues(body.error.issues)), 400);

    const planned = await planReadyWorkout(
      c.env.DB,
      c.req.param("id"),
      body.data,
      c.get("userId"),
      c.get("locale"),
    );

    if (!planned.ok) return c.json(planned.body, planned.status);

    if (planned.replay) c.header("X-Idempotent-Replay", "true");

    return c.json(planned.plan, planned.replay ? 200 : 201);
  });

  return app;
}
