import { Hono } from "hono";
import { aiCoachRoutes } from "./ai-coach";
import { endurancePlanRoutes } from "./endurance-plans";
import { planRoutes } from "./plans";
import { programReadRoutes } from "./program-reads";
import { programRunRoutes } from "./program-runs";
import { programRoutes } from "./programs";
import { readyWorkoutRoutes } from "./ready-workouts";
import { templateRoutes } from "./templates";
import { requireUser, type Clock } from "./training-support";

/** Plans, templates, and routines. Every route is scoped to the bearer token's user. */
export function planningRoutes(clock: Clock): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();
  app.route("/api/coach", aiCoachRoutes(clock));

  app.use("/api/plans/*", requireUser);
  // Hono's "/x/*" also matches "/x": one guard covers the collection and its items.
  app.use("/api/endurance-plans/*", requireUser);
  app.use("/api/plan-editing", requireUser);
  app.use("/api/plan-series/*", requireUser);
  app.use("/api/templates/*", requireUser);
  app.use("/api/programs/*", requireUser);
  app.use("/api/program-runs/*", requireUser);
  app.use("/api/ready-workouts/*", requireUser);

  app.route("/", planRoutes(clock));
  app.route("/", endurancePlanRoutes(clock));
  app.route("/", templateRoutes(clock));
  app.route("/", programReadRoutes());
  app.route("/", programRoutes());
  app.route("/", programRunRoutes(clock));
  app.route("/", readyWorkoutRoutes());

  return app;
}
