import { Hono } from "hono";
import { findExercise } from "../db/exercises";
import { findExerciseSettings, replaceExerciseSettings } from "../db/exercise-settings";
import { exerciseSettingsPutSchema } from "../exercise-schemas";
import { validationError } from "../http";
import { zodIssues } from "../schemas";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

/** Machine settings (#94): one list per user and catalog or own exercise. */
export function exerciseSettingsRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises/:id/settings", async (c) => {
    const userId = c.get("userId");
    const exercise = await findExercise(c.env.DB, c.req.param("id"), userId);

    if (exercise === undefined) return c.json(notFound("exercise"), 404);

    return c.json(await findExerciseSettings(c.env.DB, userId, exercise.id));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.put("/api/exercises/:id/settings", async (c) => {
    const userId = c.get("userId");
    const exercise = await findExercise(c.env.DB, c.req.param("id"), userId);

    if (exercise === undefined) return c.json(notFound("exercise"), 404);

    const body = exerciseSettingsPutSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid settings.", zodIssues(body.error.issues)), 400);

    const saved = await replaceExerciseSettings(
      c.env.DB,
      userId,
      exercise.id,
      body.data.settings,
      new Date().toISOString(),
    );

    return c.json(saved);
  });

  return app;
}
