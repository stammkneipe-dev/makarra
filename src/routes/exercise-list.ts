import { Hono } from "hono";
import { exerciseListQuerySchema } from "../exercise-schemas";
import { validationError } from "../http";
import { zodIssues } from "../schemas";
import { exerciseList } from "../services/gym-exercises";
import { exerciseSettingsRoutes } from "./exercise-settings";
import { exerciseSimilarRoutes } from "./exercise-similar";
import type { TrainingEnv } from "./training-support";

/**
 * GET /api/exercises: catalog and own exercises; gym=active applies the active gym (ADR-038). Also
 * mounts the swap and settings routes.
 */
export function exerciseListRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises", async (c) => {
    const query = exerciseListQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const exercises = await exerciseList(
      c.env.DB,
      c.get("userId"),
      {
        scope: query.data.include_archived === "true" ? "all" : "active",
        gym: query.data.gym,
        summary: query.data.fields === "summary",
      },
      c.get("locale"),
    );

    return c.json({ exercises });
  });

  app.route("/", exerciseSimilarRoutes());
  app.route("/", exerciseSettingsRoutes());

  return app;
}
