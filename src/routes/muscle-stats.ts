import { Hono } from "hono";
import { volumeSetsInWindow } from "../db/muscle-volume";
import { berlinToday, weekWindow } from "../domain/dates";
import { muscleVolume } from "../domain/muscle-volume";
import { validationError } from "../http";
import { zodIssues } from "../schemas";
import { progressionQuerySchema } from "../stats-schemas";
import type { MuscleVolume } from "../muscle-types";
import type { Clock, TrainingEnv } from "./training-support";

/** The same ISO-week window as /api/stats/weeks. */
export async function muscleVolumeFor(
  db: Readonly<D1Database>,
  userId: string,
  now: number,
  weeks: number,
): Promise<MuscleVolume> {
  const spans = weekWindow(berlinToday(now), weeks);
  const from = spans.at(0)?.week_start ?? "";
  const to = spans.at(-1)?.week_end ?? "";

  return muscleVolume(spans, await volumeSetsInWindow(db, userId, from, to));
}

export function muscleStatsRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/stats/muscles", async (c) => {
    const query = progressionQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    return c.json(await muscleVolumeFor(c.env.DB, c.get("userId"), clock(), query.data.weeks));
  });

  return app;
}
