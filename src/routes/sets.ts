import { Hono } from "hono";
import { findExercise } from "../db/exercises";
import { findOwnedEntry } from "../db/session-entries";
import { deleteSet, findOwnedSet, insertSet, ownedSetKind, updateSet } from "../db/sets";
import { heldInput, loggedSet, type SetInput, setKindOf } from "../domain/set-kind";
import { validationError } from "../http";
import { zodIssues } from "../schemas";
import { type SetPatch, setCreateSchema, setPatchSchema } from "../set-schemas";
import type { SetEntry, SetKind } from "../types";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

export function setRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", setAppendRoutes());
  app.route("/", setItemRoutes());

  return app;
}

/**
 * Omitted fields keep their stored value; null clears distance_m and level. On a time set an old
 * app's changed reps without duration_s are the seconds held (heldInput); its unchanged reps 1
 * keep the stored duration.
 */
function mergeSet(set: Readonly<SetEntry>, sent: Readonly<SetPatch>, kind: SetKind): SetInput {
  const changedReps = sent.reps !== undefined && sent.reps !== set.reps;
  const stale = kind === "time" && (changedReps || set.duration_s === null);
  const patch = stale ? { ...sent, ...heldInput(sent) } : sent;

  return {
    reps: patch.reps ?? set.reps,
    weight_kg: patch.weight_kg ?? set.weight_kg,
    duration_s: patch.duration_s ?? set.duration_s,
    distance_m: patch.distance_m === undefined ? set.distance_m : patch.distance_m,
    level: patch.level === undefined ? set.level : patch.level,
    set_type: patch.set_type ?? set.set_type,
    rpe: patch.rpe === undefined ? set.rpe : patch.rpe,
    rir: patch.rir === undefined ? set.rir : patch.rir,
  };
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
    const kind = exercise === undefined ? undefined : setKindOf(exercise);
    const set = loggedSet(kind ?? "strength", body.data, body.data.warmup ?? false);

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
    // Omitted warmup keeps the stored role, so an old app's patch never turns a warm-up into a work set.
    const warmup = body.data.warmup ?? set.warmup;
    const setKind = kind ?? "strength";
    const merged = loggedSet(setKind, mergeSet(set, body.data, setKind), warmup);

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
