import { Hono } from "hono";
import { findProfile } from "../db/account";
import { sessionDayCounts } from "../db/stats";
import { berlinToday, weekWindow } from "../domain/dates";
import { weekStats } from "../domain/weeks";
import { validationError } from "../http";
import { weeksQuerySchema, zodIssues } from "../schemas";
import { progressionStatsRoutes } from "./progression-stats";
import type { WeeksResponse } from "../types";
import type { Clock, TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

/** The ISO weeks ending with the current Berlin week; target defaults to the profile's. */
export async function weekStatsFor(
  db: Readonly<D1Database>,
  userId: string,
  now: number,
  query: Readonly<{ weeks: number; target?: number | undefined }>,
): Promise<WeeksResponse | undefined> {
  const profile = await findProfile(db, userId);

  if (profile === undefined) return undefined;

  const target = query.target ?? profile.weekly_strength_target;
  const spans = weekWindow(berlinToday(now), query.weeks);
  const from = spans.at(0)?.week_start ?? "";
  const to = spans.at(-1)?.week_end ?? "";
  const days = await sessionDayCounts(db, userId, from, to);

  return { target, weeks: weekStats(spans, days, target) };
}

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
