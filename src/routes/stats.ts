import { Hono } from "hono";
import { findProfile } from "../db/account";
import { sessionDayCounts } from "../db/stats";
import { berlinToday, weekWindow } from "../domain/dates";
import { weekStats } from "../domain/weeks";
import { validationError } from "../http";
import { weeksQuerySchema, zodIssues } from "../schemas";
import { progressionStatsRoutes } from "./progression-stats";
import type { Clock, TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

export function statsRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/stats/weeks", async (c) => {
    const userId = c.get("userId");
    const query = weeksQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const profile = await findProfile(c.env.DB, userId);

    if (profile === undefined) return c.json(notFound("profile"), 404);

    const target = query.data.target ?? profile.weekly_strength_target;
    const spans = weekWindow(berlinToday(clock()), query.data.weeks);
    const from = spans.at(0)?.week_start ?? "";
    const to = spans.at(-1)?.week_end ?? "";
    const days = await sessionDayCounts(c.env.DB, userId, from, to);

    return c.json({ target, weeks: weekStats(spans, days, target) });
  });

  app.route("/", progressionStatsRoutes(clock));

  return app;
}
