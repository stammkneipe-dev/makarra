import { Hono } from "hono";
import { berlinToday } from "../domain/dates";
import { validationError } from "../http";
import { seriesApplySchema, seriesPreviewSchema } from "../plan-series-schemas";
import { zodIssues } from "../schemas";
import { applySeries, previewSeries } from "../services/plan-series";
import type { Clock, TrainingEnv } from "./training-support";

export function planSeriesRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/plan-series/preview", async (c) => {
    const body = seriesPreviewSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid series preview.", zodIssues(body.error.issues)), 400);

    const result = await previewSeries(
      c.env.DB,
      body.data,
      c.get("userId"),
      berlinToday(clock()),
      c.get("locale"),
    );

    return result.ok ? c.json({ preview: result.preview }) : c.json(result.body, result.status);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/plan-series/apply", async (c) => {
    const body = seriesApplySchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid series apply.", zodIssues(body.error.issues)), 400);

    const now = clock();

    const result = await applySeries(
      c.env.DB,
      body.data,
      c.get("userId"),
      berlinToday(now),
      new Date(now).toISOString(),
      c.get("locale"),
    );

    return result.ok ? c.json({ applied: result.applied }) : c.json(result.body, result.status);
  });

  return app;
}
