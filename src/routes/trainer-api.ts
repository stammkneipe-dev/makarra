import { Hono } from "hono";
import { coachPlanRoutes } from "./coach-plans";
import { enduranceTrainerApiRoutes } from "./endurance-trainer";
import type { Clock, TrainingEnv } from "./training-support";

/**
 * Everything a trainer may do over the API for a linked athlete: strength plans and endurance
 * drafts. Each family checks the athlete's plans grant itself; the caller only authenticates.
 */
export function trainerApiRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", coachPlanRoutes(clock));
  app.route("/", enduranceTrainerApiRoutes(clock));

  return app;
}
