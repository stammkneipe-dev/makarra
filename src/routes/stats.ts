import { Hono } from "hono";
import { validationError } from "../http";
import { weeksQuerySchema, zodIssues } from "../schemas";
import { progressionStatsRoutes } from "./progression-stats";
import { weekStatsFor } from "../services/stats";
import type { TrainingEnv, Clock } from "./training-support";
import { notFound } from "./training-support";

export function statsRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/stats/weeks", async (c) => {
    const userId = c.get("userId");
    const query = weeksQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const stats = await weekStatsFor(c.env.DB, userId, clock(), query.data);

    return stats === undefined ? c.json(notFound("profile"), 404) : c.json(stats);
  });

  app.route("/", progressionStatsRoutes(clock));

  return app;
}
