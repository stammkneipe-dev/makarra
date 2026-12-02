import { Hono } from "hono";
import { findExercise } from "../db/exercises";
import {
  deleteEntry,
  findOwnedEntry,
  insertEntry,
  positionTaken,
  readEntry,
  updateEntry,
} from "../db/session-entries";
import { deleteSet, findOwnedSet, insertSet, updateSet } from "../db/sets";
import { findSession } from "../db/sessions";
import { errorBody, validationError } from "../http";
import {
  entryCreateSchema,
  entryPatchSchema,
  setCreateSchema,
  setPatchSchema,
  zodIssues,
} from "../schemas";
import type { TrainingEnv } from "./training-support";
import { attachRefusal, notFound } from "./training-support";

export function sessionEntryRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", entryCreateRoutes());
  app.route("/", entryItemRoutes());
  app.route("/", entryDeleteRoutes());
  app.route("/", setAppendRoutes());
  app.route("/", setRoutes());

  return app;
}

function entryCreateRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/sessions/:id/exercises", async (c) => {
    const userId = c.get("userId");
    const session = await findSession(c.env.DB, c.req.param("id"), userId);

    if (session === undefined) return c.json(notFound("session"), 404);

    if (session.type === "bike")
      return c.json(errorBody("conflict", "A bike session has no exercises."), 409);

    const body = entryCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid exercise entry.", zodIssues(body.error.issues)), 400);

    const refusal = attachRefusal(
      await findExercise(c.env.DB, body.data.exercise_id, userId),
      body.data.exercise_id,
    );

    if (refusal !== undefined) return c.json(refusal.body, refusal.status);

    const entry = await insertEntry(c.env.DB, session.id, body.data, new Date().toISOString());

    return c.json(await readEntry(c.env.DB, entry), 201);
  });

  return app;
}

function entryItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/session-exercises/:id", async (c) => {
    const userId = c.get("userId");
    const entry = await findOwnedEntry(c.env.DB, c.req.param("id"), userId);

    if (entry === undefined) return c.json(notFound("session exercise"), 404);

    const body = entryPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid exercise entry.", zodIssues(body.error.issues)), 400);

    const exerciseId = body.data.exercise_id;

    const refusal =
      exerciseId === undefined
        ? undefined
        : attachRefusal(await findExercise(c.env.DB, exerciseId, userId), exerciseId);

    if (refusal !== undefined) return c.json(refusal.body, refusal.status);

    const updated = {
      ...entry,
      exerciseId: exerciseId ?? entry.exerciseId,
      position: body.data.position ?? entry.position,
      notes: body.data.notes === undefined ? entry.notes : body.data.notes,
    };

    if (await positionTaken(c.env.DB, updated))
      return c.json(errorBody("conflict", "Position taken."), 409);

    await updateEntry(c.env.DB, updated, userId, new Date().toISOString());

    return c.json(await readEntry(c.env.DB, updated));
  });

  return app;
}

function entryDeleteRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/session-exercises/:id", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");

    if ((await findOwnedEntry(c.env.DB, id, userId)) === undefined)
      return c.json(notFound("session exercise"), 404);

    await deleteEntry(c.env.DB, id, userId, new Date().toISOString());

    return c.json({ deleted: true, id });
  });

  return app;
}

function setAppendRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/session-exercises/:id/sets", async (c) => {
    const entry = await findOwnedEntry(c.env.DB, c.req.param("id"), c.get("userId"));

    if (entry === undefined) return c.json(notFound("session exercise"), 404);

    const body = setCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid set.", zodIssues(body.error.issues)), 400);

    return c.json(await insertSet(c.env.DB, entry.id, body.data, new Date().toISOString()), 201);
  });

  return app;
}

function setRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/sets/:id", async (c) => {
    const userId = c.get("userId");
    const set = await findOwnedSet(c.env.DB, c.req.param("id"), userId);

    if (set === undefined) return c.json(notFound("set"), 404);

    const body = setPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid set.", zodIssues(body.error.issues)), 400);

    const updated = {
      ...set,
      reps: body.data.reps ?? set.reps,
      weight_kg: body.data.weight_kg ?? set.weight_kg,
    };

    await updateSet(c.env.DB, updated, userId, new Date().toISOString());

    return c.json(updated);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/sets/:id", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");

    if ((await findOwnedSet(c.env.DB, id, userId)) === undefined)
      return c.json(notFound("set"), 404);

    await deleteSet(c.env.DB, id, userId, new Date().toISOString());

    return c.json({ deleted: true, id });
  });

  return app;
}
