import { Hono } from "hono";
import {
  deleteEntry,
  findOwnedEntry,
  insertEntry,
  positionTaken,
  readEntry,
  updateEntry,
} from "../db/session-entries";
import { findSession } from "../db/sessions";
import { checkEntry, loggedSet } from "../domain/set-kind";
import { errorBody, validationError } from "../http";
import { zodIssues } from "../schemas";
import { entryCreateSchema, entryPatchSchema } from "../set-schemas";
import { setRoutes } from "./sets";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";
import { entriesAfter, entryTarget, groupIssue, swapRefusal } from "./entry-groups";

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
    const session = await findSession(c.env.DB, c.req.param("id"), userId, c.get("locale"));

    if (session === undefined) return c.json(notFound("session"), 404);

    if (session.type !== "strength")
      return c.json(errorBody("conflict", "A " + session.type + " session has no exercises."), 409);

    const body = entryCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid exercise entry.", zodIssues(body.error.issues)), 400);

    const exerciseId = body.data.exercise_id;
    const target = await entryTarget(c.env.DB, exerciseId, userId);

    if (!target.ok) return c.json(target.refusal.body, target.refusal.status);

    const checked = checkEntry({ entry: body.data, kind: target.kind }, loggedSet);

    if (!checked.ok)
      return c.json(validationError("Invalid exercise entry.", [checked.issue]), 400);

    const after = [...session.exercises, { ...body.data, superset: body.data.superset ?? null }];
    const grouped = await groupIssue(c.env.DB, after, userId);

    if (grouped !== undefined)
      return c.json(validationError("Invalid exercise entry.", [grouped]), 400);

    const entry = await insertEntry(c.env.DB, session.id, checked.value, new Date().toISOString());

    return c.json(await readEntry(c.env.DB, entry, c.get("locale")), 201);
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
      superset: body.data.superset === undefined ? entry.superset : body.data.superset,
    };

    if (await positionTaken(c.env.DB, updated))
      return c.json(errorBody("conflict", "Position taken."), 409);

    const after = await entriesAfter(c.env.DB, updated, c.get("locale"));
    const grouped = await groupIssue(c.env.DB, after, userId);

    if (grouped !== undefined)
      return c.json(validationError("Invalid exercise entry.", [grouped]), 400);

    await updateEntry(c.env.DB, updated, userId, new Date().toISOString());

    return c.json(await readEntry(c.env.DB, updated, c.get("locale")));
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
