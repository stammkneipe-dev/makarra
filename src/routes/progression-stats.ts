import { Hono } from "hono";
import { muscleStatsRoutes } from "./muscle-stats";
import { validationError } from "../http";
import { zodIssues } from "../schemas";
import { progressionQuerySchema } from "../stats-schemas";
import { progressionFor } from "../services/stats";
import type { TrainingEnv, Clock } from "./training-support";

export function progressionStatsRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/stats/progression", async (c) => {
    const query = progressionQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    return c.json(
      await progressionFor(c.env.DB, c.get("userId"), clock(), query.data.weeks, c.get("locale")),
    );
  });

  app.route("/", muscleStatsRoutes(clock));

  return app;
}
