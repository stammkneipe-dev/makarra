import { Hono } from "hono";
import {
  deleteExercise,
  exerciseInUse,
  findExercise,
  insertExercise,
  listExercises,
  updateExercise,
} from "../db/exercises";
import { exerciseInPlan } from "../db/plans";
import { exerciseInProgram } from "../db/programs";
import { exerciseInTemplate } from "../db/templates";
import { errorBody, validationError } from "../http";
import { exerciseCreateSchema, exercisePatchSchema, zodIssues } from "../schemas";
import type { Exercise } from "../types";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

const GLOBAL_CONFLICT = errorBody("conflict", "Global exercises cannot be changed.");

export function exerciseRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", exerciseCollectionRoutes());
  app.route("/", exerciseItemRoutes());
  app.route("/", exerciseDeleteRoutes());

  return app;
}

function exerciseCollectionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises", async (c) =>
    c.json({ exercises: await listExercises(c.env.DB, c.get("userId")) }),
  );

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/exercises", async (c) => {
    const body = exerciseCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid exercise.", zodIssues(body.error.issues)), 400);

    const exercise: Exercise = {
      id: body.data.id ?? crypto.randomUUID(),
      user_id: c.get("userId"),
      name: body.data.name,
      muscle_group: body.data.muscle_group,
      kind: body.data.kind,
      video_url: body.data.video_url ?? null,
      name_de: null,
      instructions: [],
      instructions_de: [],
      image_count: 0,
      muscles: [],
      created_at: new Date().toISOString(),
    };

    const inserted = await insertExercise(c.env.DB, exercise);

    if (!inserted)
      return c.json(
        {
          error: { code: "conflict", message: "Exercise id taken.", details: { id: exercise.id } },
        },
        409,
      );

    return c.json(exercise, 201);
  });

  return app;
}

function exerciseItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/exercises/:id", async (c) => {
    const exercise = await findExercise(c.env.DB, c.req.param("id"), c.get("userId"));

    return exercise === undefined ? c.json(notFound("exercise"), 404) : c.json(exercise);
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

    const updated: Exercise = {
      ...exercise,
      name: body.data.name ?? exercise.name,
      muscle_group: body.data.muscle_group ?? exercise.muscle_group,
      video_url: body.data.video_url === undefined ? exercise.video_url : body.data.video_url,
    };

    await updateExercise(c.env.DB, updated, userId);

    return c.json(updated);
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

    if (
      (await exerciseInUse(c.env.DB, id)) ||
      (await exerciseInPlan(c.env.DB, id)) ||
      (await exerciseInTemplate(c.env.DB, id)) ||
      (await exerciseInProgram(c.env.DB, id))
    )
      return c.json(
        { error: { code: "conflict", message: "Exercise is still used.", details: { id } } },
        409,
      );

    await deleteExercise(c.env.DB, id, userId);

    return c.json({ deleted: true, id });
  });

  return app;
}
