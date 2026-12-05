import { Hono } from "hono";
import { localizedExercise, localizedExercises } from "../db/exercise-translations";
import { deleteExercise, findExercise, listExercises } from "../db/exercises";
import { requestLocale } from "../domain/locale";
import {
  exerciseCreateSchema,
  exerciseListQuerySchema,
  exercisePatchSchema,
  exerciseReadQuerySchema,
} from "../exercise-schemas";
import { errorBody, validationError } from "../http";
import { zodIssues } from "../schemas";
import { exerciseSettingsRoutes } from "./exercise-settings";
import { createOwnExercise, exerciseUsed, patchOwnExercise } from "./exercise-support";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

const GLOBAL_CONFLICT = errorBody("conflict", "Global exercises cannot be changed.");

export function exerciseRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", exerciseCollectionRoutes());
  app.route("/", exerciseItemRoutes());
  app.route("/", exerciseDeleteRoutes());
  app.route("/", exerciseSettingsRoutes());

  return app;
}

function exerciseCollectionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises", async (c) => {
    const query = exerciseListQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const scope = query.data.include_archived === "true" ? "all" : "active";
    const locale = requestLocale(query.data.locale, c.req.header("Accept-Language"));
    const exercises = await listExercises(c.env.DB, c.get("userId"), scope);

    c.header("Vary", "Accept-Language");

    return c.json({ exercises: await localizedExercises(c.env.DB, exercises, locale) });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/exercises", async (c) => {
    const body = exerciseCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid exercise.", zodIssues(body.error.issues)), 400);

    const outcome = await createOwnExercise(
      c.env.DB,
      body.data,
      c.get("userId"),
      new Date().toISOString(),
    );

    if (!outcome.ok) return c.json(outcome.body, outcome.status);

    return c.json(await localizedExercise(c.env.DB, outcome.exercise, "en"), 201);
  });

  return app;
}

function exerciseItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises/:id", async (c) => {
    const query = exerciseReadQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const exercise = await findExercise(c.env.DB, c.req.param("id"), c.get("userId"));

    if (exercise === undefined) return c.json(notFound("exercise"), 404);

    const locale = requestLocale(query.data.locale, c.req.header("Accept-Language"));

    c.header("Vary", "Accept-Language");

    return c.json(await localizedExercise(c.env.DB, exercise, locale));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/exercises/:id", async (c) => {
    const userId = c.get("userId");
    const exercise = await findExercise(c.env.DB, c.req.param("id"), userId);

    if (exercise === undefined) return c.json(notFound("exercise"), 404);

    if (exercise.user_id === null) return c.json(GLOBAL_CONFLICT, 409);

    const body = exercisePatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid exercise patch.", zodIssues(body.error.issues)), 400);

    const outcome = await patchOwnExercise(
      c.env.DB,
      exercise,
      body.data,
      userId,
      new Date().toISOString(),
    );

    if (!outcome.ok) return c.json(outcome.body, outcome.status);

    return c.json(await localizedExercise(c.env.DB, outcome.exercise, "en"));
  });

  return app;
}

function exerciseDeleteRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/exercises/:id", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");
    const exercise = await findExercise(c.env.DB, id, userId);

    if (exercise === undefined) return c.json(notFound("exercise"), 404);

    if (exercise.user_id === null) return c.json(GLOBAL_CONFLICT, 409);

    if (await exerciseUsed(c.env.DB, id))
      return c.json(
        {
          error: {
            code: "conflict",
            message: "Exercise is still used.",
            details: { id, reason: "in_use" },
          },
        },
        409,
      );

    await deleteExercise(c.env.DB, id, userId);

    return c.json({ deleted: true, id });
  });

  return app;
}
