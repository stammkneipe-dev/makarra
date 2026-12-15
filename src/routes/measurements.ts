import { Hono } from "hono";
import {
  deleteMeasurement,
  findMeasurement,
  insertMeasurement,
  listMeasurements,
  updateMeasurement,
} from "../db/measurements";
import { validationError } from "../http";
import {
  measurementCreateSchema,
  measurementListQuerySchema,
  measurementPatchSchema,
  measurementTrendQuerySchema,
} from "../measurement-schemas";
import { zodIssues } from "../schemas";
import { measurementTaken, measurementTrendFor } from "../services/measurements";
import type { Measurement } from "../measurement-types";
import type { TrainingEnv, Clock } from "./training-support";
import { notFound } from "./training-support";

export function measurementRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // The literal trend path must be registered before the :id item routes.
  app.route("/", measurementTrendRoutes(clock));
  app.route("/", measurementCollectionRoutes());
  app.route("/", measurementItemRoutes());
  app.route("/", measurementDeleteRoutes());

  return app;
}

function measurementTrendRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/measurements/trend", async (c) => {
    const query = measurementTrendQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const trend = await measurementTrendFor(
      c.env.DB,
      c.get("userId"),
      clock(),
      query.data.kind,
      query.data.weeks,
    );

    return c.json(trend);
  });

  return app;
}

function measurementCollectionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/measurements", async (c) => {
    const query = measurementListQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const entries = await listMeasurements(
      c.env.DB,
      c.get("userId"),
      query.data.limit,
      query.data.kind,
    );

    return c.json({ entries });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/measurements", async (c) => {
    const userId = c.get("userId");
    const body = measurementCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid measurement.", zodIssues(body.error.issues)), 400);

    const entry: Measurement = {
      id: crypto.randomUUID(),
      measured_on: body.data.measured_on,
      kind: body.data.kind,
      value_cm: body.data.value_cm,
      notes: body.data.notes ?? null,
      created_at: new Date().toISOString(),
    };

    const inserted = await insertMeasurement(c.env.DB, entry, userId);

    if (!inserted)
      return c.json(await measurementTaken(c.env.DB, entry.measured_on, entry.kind, userId), 409);

    return c.json(entry, 201);
  });

  return app;
}

function measurementItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/measurements/:id", async (c) => {
    const entry = await findMeasurement(c.env.DB, c.req.param("id"), c.get("userId"));

    return entry === undefined ? c.json(notFound("measurement"), 404) : c.json(entry);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/measurements/:id", async (c) => {
    const userId = c.get("userId");
    const entry = await findMeasurement(c.env.DB, c.req.param("id"), userId);

    if (entry === undefined) return c.json(notFound("measurement"), 404);

    const body = measurementPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(
        validationError("Invalid measurement patch.", zodIssues(body.error.issues)),
        400,
      );

    const updated: Measurement = {
      ...entry,
      measured_on: body.data.measured_on ?? entry.measured_on,
      kind: body.data.kind ?? entry.kind,
      value_cm: body.data.value_cm ?? entry.value_cm,
      notes: body.data.notes === undefined ? entry.notes : body.data.notes,
    };

    const saved = await updateMeasurement(c.env.DB, updated, userId);

    if (!saved)
      return c.json(
        await measurementTaken(c.env.DB, updated.measured_on, updated.kind, userId),
        409,
      );

    return c.json(updated);
  });

  return app;
}

function measurementDeleteRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/measurements/:id", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");

    if ((await findMeasurement(c.env.DB, id, userId)) === undefined)
      return c.json(notFound("measurement"), 404);

    await deleteMeasurement(c.env.DB, id, userId);

    return c.json({ deleted: true, id });
  });

  return app;
}
