import { Hono } from "hono";
import { localizedExercise } from "../db/exercise-translations";
import { findExercise } from "../db/exercises";
import { exerciseHistory, exerciseSets, latestExerciseSets } from "../db/stats";
import { requestLocale } from "../domain/locale";
import { personalBest } from "../domain/personal-best";
import { suggestProgression } from "../domain/progression";
import { validationError } from "../http";
import { listQuerySchema, zodIssues } from "../schemas";
import type { TrainingEnv } from "./training-support";
import { strengthLookup } from "./training-support";

export function exerciseStatsRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", exerciseHistoryRoutes());

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises/:id/personal-best", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");
    const lookup = strengthLookup(await findExercise(c.env.DB, id, userId), id);

    if (!lookup.found) return c.json(lookup.body, lookup.status);

    return c.json(personalBest(id, await exerciseSets(c.env.DB, id, userId)));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises/:id/progression", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");
    const lookup = strengthLookup(await findExercise(c.env.DB, id, userId), id);

    if (!lookup.found) return c.json(lookup.body, lookup.status);

    const suggestion = suggestProgression(await latestExerciseSets(c.env.DB, id, userId));

    return c.json({ exercise_id: id, suggestion });
  });

  return app;
}

function exerciseHistoryRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises/:id/history", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");
    const lookup = strengthLookup(await findExercise(c.env.DB, id, userId), id);

    if (!lookup.found) return c.json(lookup.body, lookup.status);

    const query = listQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const entries = await exerciseHistory(c.env.DB, id, userId, query.data.limit);
    const locale = requestLocale(c.req.query("locale"), c.req.header("Accept-Language"));
    const exercise = await localizedExercise(c.env.DB, lookup.exercise, locale);

    c.header("Vary", "Accept-Language");

    return c.json({ exercise, entries });
  });

  return app;
}
