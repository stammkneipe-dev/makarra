import { Hono } from "hono";
import { strengthSetsInWindow } from "../db/progression";
import { berlinToday, weekWindow } from "../domain/dates";
import { progressionOverview } from "../domain/progression-overview";
import { muscleStatsRoutes } from "./muscle-stats";
import { validationError } from "../http";
import { zodIssues } from "../schemas";
import { progressionQuerySchema } from "../stats-schemas";
import type { ProgressionOverview } from "../types";
import type { Clock, Locale, TrainingEnv } from "./training-support";

/** The same ISO-week window as /api/stats/weeks: the current Berlin week and weeks - 1 before. */
export async function progressionFor(
  db: Readonly<D1Database>,
  userId: string,
  now: number,
  weeks: number,
  locale: Locale = "en",
): Promise<ProgressionOverview> {
  const spans = weekWindow(berlinToday(now), weeks);
  const from = spans.at(0)?.week_start ?? "";
  const to = spans.at(-1)?.week_end ?? "";
  const sets = await strengthSetsInWindow(db, userId, from, to, locale);

  return { exercises: progressionOverview(sets) };
}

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
