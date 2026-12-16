import { Hono } from "hono";
import { accountRoutes } from "./account";
import { bodyRoutes } from "./body";
import { exerciseStatsRoutes } from "./exercise-stats";
import { exerciseRoutes } from "./exercises";
import { profileRoutes } from "./profile";
import { sessionEntryRoutes } from "./session-entries";
import { sessionRoutes } from "./sessions";
import { statsRoutes } from "./stats";
import type { Clock } from "./training-support";
import { requireUser } from "./training-support";

/** Every route scoped to the bearer token's user. */
export function userApiRoutes(clock: Clock): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // Hono's "/x/*" also matches "/x", so one guard covers each collection and its items.
  for (const path of [
    "/api/exercises/*",
    "/api/sessions/*",
    "/api/session-exercises/*",
    "/api/session-proposal",
    "/api/sets/*",
    "/api/bodyweight/*",
    "/api/gyms/*",
    "/api/measurements/*",
    "/api/progress-photos/*",
    "/api/stats/*",
    "/api/profile/*",
    "/api/export/*",
    "/api/account/*",
  ])
    app.use(path, requireUser);

  app.route("/", exerciseRoutes());
  app.route("/", exerciseStatsRoutes());
  app.route("/", sessionRoutes());
  app.route("/", sessionEntryRoutes());
  app.route("/", bodyRoutes(clock));
  app.route("/", statsRoutes(clock));
  app.route("/", profileRoutes());
  app.route("/", accountRoutes());

  return app;
}
