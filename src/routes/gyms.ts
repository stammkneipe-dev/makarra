import { Hono } from "hono";
import {
  clearActiveGym,
  deleteGym,
  findGym,
  hasGym,
  insertGym,
  listGyms,
  setActiveGym,
  updateGym,
} from "../db/gyms";
import { gymCreateSchema, gymPatchSchema } from "../gym-schemas";
import type { Gym } from "../gym-types";
import { validationError } from "../http";
import { gymNameTaken, nextEquipment, patchedGym } from "../services/gyms";
import { zodIssues } from "../schemas";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

/** Gym profiles (#291): CRUD over the user's locations and the one active choice. */
export function gymRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", gymCollectionRoutes());
  app.route("/", gymActiveRoutes());
  app.route("/", gymItemRoutes());

  return app;
}

function gymCollectionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/gyms", async (c) => {
    return c.json({ gyms: await listGyms(c.env.DB, c.get("userId")) });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/gyms", async (c) => {
    const userId = c.get("userId");
    const body = gymCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid gym.", zodIssues(body.error.issues)), 400);

    const hasExistingGym = await hasGym(c.env.DB, userId);

    const gym: Gym = {
      id: crypto.randomUUID(),
      name: body.data.name,
      ...nextEquipment({ equipment: [], equipment_detail: [] }, body.data),
      weights: body.data.weights ?? [],
      exercise_allow: body.data.exercise_allow ?? [],
      exercise_deny: body.data.exercise_deny ?? [],
      // Only the user's first gym is active by default; a cleared choice stays cleared.
      active: !hasExistingGym,
      created_at: new Date().toISOString(),
    };

    const inserted = await insertGym(c.env.DB, gym, userId);

    if (!inserted) return c.json(gymNameTaken(), 409);

    return c.json(gym, 201);
  });

  return app;
}

function gymActiveRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // Static route stays ahead of the /api/gyms/:id item routes below.
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/gyms/active", async (c) => {
    await clearActiveGym(c.env.DB, c.get("userId"));

    return c.body(null, 204);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.put("/api/gyms/:id/active", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");

    if ((await findGym(c.env.DB, id, userId)) === undefined) return c.json(notFound("gym"), 404);

    const activated = await setActiveGym(c.env.DB, id, userId);

    if (!activated) return c.json(notFound("gym"), 404);

    return c.json(await findGym(c.env.DB, id, userId));
  });

  return app;
}

function gymItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/gyms/:id", async (c) => {
    const gym = await findGym(c.env.DB, c.req.param("id"), c.get("userId"));

    return gym === undefined ? c.json(notFound("gym"), 404) : c.json(gym);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/gyms/:id", async (c) => {
    const userId = c.get("userId");
    const gym = await findGym(c.env.DB, c.req.param("id"), userId);

    if (gym === undefined) return c.json(notFound("gym"), 404);

    const body = gymPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid gym patch.", zodIssues(body.error.issues)), 400);

    const updated = patchedGym(gym, body.data);

    if (updated.exercise_allow.some((id) => updated.exercise_deny.includes(id)))
      return c.json(validationError("An exercise is either allowed or denied.", []), 400);

    const saved = await updateGym(c.env.DB, updated, userId);

    if (!saved) return c.json(gymNameTaken(), 409);

    return c.json(updated);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/gyms/:id", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");

    if ((await findGym(c.env.DB, id, userId)) === undefined) return c.json(notFound("gym"), 404);

    await deleteGym(c.env.DB, id, userId);

    return c.json({ deleted: true, id });
  });

  return app;
}
