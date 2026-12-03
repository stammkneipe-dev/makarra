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
import { findSession } from "../db/sessions";
import { checkSets, loggedSet } from "../domain/set-kind";
import { errorBody, validationError } from "../http";
import { zodIssues } from "../schemas";
import { entryCreateSchema, entryPatchSchema } from "../set-schemas";
import { setRoutes } from "./sets";
import type { AttachRefusal, TrainingEnv } from "./training-support";
import { attachable, notFound } from "./training-support";

export function sessionEntryRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", entryCreateRoutes());
  app.route("/", entryItemRoutes());
  app.route("/", entryDeleteRoutes());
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

    const exerciseId = body.data.exercise_id;
    const target = attachable(await findExercise(c.env.DB, exerciseId, userId), exerciseId);

    if (!target.ok) return c.json(target.refusal.body, target.refusal.status);

    const sets = checkSets(target.kind, body.data.sets, loggedSet);

    if (!sets.ok) return c.json(validationError("Invalid exercise entry.", [sets.issue]), 400);

    const entry = await insertEntry(
      c.env.DB,
      session.id,
      { ...body.data, sets: sets.value },
      new Date().toISOString(),
    );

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
        : await swapRefusal(c.env.DB, entry.exerciseId, exerciseId, userId);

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

/** A swap keeps the kind: strength sets cannot turn into cardio intervals or back. */
async function swapRefusal(
  db: Readonly<D1Database>,
  currentId: string,
  nextId: string,
  userId: string,
): Promise<AttachRefusal | undefined> {
  const [current, next] = await Promise.all([
    findExercise(db, currentId, userId),
    findExercise(db, nextId, userId),
  ]);

  const target = attachable(next, nextId);

  if (!target.ok) return target.refusal;

  if (current === undefined || current.kind === target.kind) return undefined;

  return {
    status: 409,
    body: {
      error: {
        code: "conflict",
        message: "The logged sets do not fit an exercise of another kind.",
        details: { id: nextId, reason: "exercise_kind" },
      },
    },
  };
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
