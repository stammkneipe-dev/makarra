import { Hono } from "hono";
import { findExercise } from "../db/exercises";
import { findOwnedEntry } from "../db/session-entries";
import { deleteSet, findOwnedSet, insertSet, ownedSetKind, updateSet } from "../db/sets";
import { loggedSet, type SetInput } from "../domain/set-kind";
import { validationError } from "../http";
import { zodIssues } from "../schemas";
import { type SetPatch, setCreateSchema, setPatchSchema } from "../set-schemas";
import type { SetEntry } from "../types";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

export function setRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", setAppendRoutes());
  app.route("/", setItemRoutes());

  return app;
}

/** Omitted fields keep their stored value; null clears distance_m and level. */
function mergeSet(set: Readonly<SetEntry>, patch: Readonly<SetPatch>): SetInput {
  return {
    reps: patch.reps ?? set.reps,
    weight_kg: patch.weight_kg ?? set.weight_kg,
    duration_s: patch.duration_s ?? set.duration_s,
    distance_m: patch.distance_m === undefined ? set.distance_m : patch.distance_m,
    level: patch.level === undefined ? set.level : patch.level,
  };
}

/** Omitted warmup keeps the stored role, so an old app's patch never turns a warm-up into a work set. */
function setKind(kind: string | undefined): "cardio" | "strength" {
  return kind === "cardio" ? "cardio" : "strength";
}

function setAppendRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/session-exercises/:id/sets", async (c) => {
    const userId = c.get("userId");
    const entry = await findOwnedEntry(c.env.DB, c.req.param("id"), userId);

    if (entry === undefined) return c.json(notFound("session exercise"), 404);

    const body = setCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid set.", zodIssues(body.error.issues)), 400);

    const exercise = await findExercise(c.env.DB, entry.exerciseId, userId);
    const set = loggedSet(setKind(exercise?.kind), body.data, body.data.warmup ?? false);

    if (!set.ok) return c.json(validationError("Invalid set.", [set.issue]), 400);

    return c.json(await insertSet(c.env.DB, entry.id, set.value, new Date().toISOString()), 201);
  });

  return app;
}

function setItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/sets/:id", async (c) => {
    const userId = c.get("userId");
    const set = await findOwnedSet(c.env.DB, c.req.param("id"), userId);

    if (set === undefined) return c.json(notFound("set"), 404);

    const body = setPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid set.", zodIssues(body.error.issues)), 400);

    const kind = await ownedSetKind(c.env.DB, set.id, userId);
    const warmup = body.data.warmup ?? set.warmup;
    const merged = loggedSet(setKind(kind), mergeSet(set, body.data), warmup);

    if (!merged.ok) return c.json(validationError("Invalid set.", [merged.issue]), 400);

    const updated: SetEntry = { ...set, ...merged.value };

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
