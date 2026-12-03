import { Hono } from "hono";
import {
  bodyweightBetween,
  deleteBodyweight,
  findBodyweight,
  findBodyweightOn,
  insertBodyweight,
  listBodyweight,
  updateBodyweight,
} from "../db/bodyweight";
import { addDays, berlinToday } from "../domain/dates";
import { bodyweightTrend } from "../domain/trend";
import { validationError } from "../http";
import {
  bodyweightCreateSchema,
  bodyweightPatchSchema,
  listQuerySchema,
  trendQuerySchema,
  zodIssues,
} from "../schemas";
import type { TrendResponse } from "../trend-types";
import type { Bodyweight, ErrorBody } from "../types";
import type { Clock, TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

export function bodyweightRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // The literal trend path must be registered before the :id item routes.
  app.route("/", bodyweightTrendRoutes(clock));
  app.route("/", bodyweightCollectionRoutes());
  app.route("/", bodyweightItemRoutes());
  app.route("/", bodyweightDeleteRoutes());

  return app;
}

/** A rolling window of whole weeks that ends on Berlin today. */
export async function bodyweightTrendFor(
  db: Readonly<D1Database>,
  userId: string,
  now: number,
  weeks: number,
): Promise<TrendResponse> {
  const to = berlinToday(now);
  const from = addDays(to, 1 - 7 * weeks);

  return bodyweightTrend(from, to, await bodyweightBetween(db, userId, from, to));
}

/** The taken date answer; it names the row that already holds the date. */
export async function dateTaken(
  db: Readonly<D1Database>,
  measuredOn: string,
  userId: string,
): Promise<ErrorBody> {
  const existing = await findBodyweightOn(db, measuredOn, userId);
  const message = "A weigh-in already exists on that date.";
  const reason = "measured_on_taken";

  // The holder can be deleted between the refused write and this read.
  if (existing === undefined) return { error: { code: "conflict", message, details: { reason } } };

  return { error: { code: "conflict", message, details: { id: existing.id, reason } } };
}

function bodyweightTrendRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/bodyweight/trend", async (c) => {
    const query = trendQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    return c.json(await bodyweightTrendFor(c.env.DB, c.get("userId"), clock(), query.data.weeks));
  });

  return app;
}

function bodyweightCollectionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/bodyweight", async (c) => {
    const query = listQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    return c.json({ entries: await listBodyweight(c.env.DB, c.get("userId"), query.data.limit) });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/bodyweight", async (c) => {
    const userId = c.get("userId");
    const body = bodyweightCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid weigh-in.", zodIssues(body.error.issues)), 400);

    const entry: Bodyweight = {
      id: crypto.randomUUID(),
      measured_on: body.data.measured_on,
      weight_kg: body.data.weight_kg,
      notes: body.data.notes ?? null,
      created_at: new Date().toISOString(),
    };

    const inserted = await insertBodyweight(c.env.DB, entry, userId);

    if (!inserted) return c.json(await dateTaken(c.env.DB, entry.measured_on, userId), 409);

    return c.json(entry, 201);
  });

  return app;
}

function bodyweightItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/bodyweight/:id", async (c) => {
    const entry = await findBodyweight(c.env.DB, c.req.param("id"), c.get("userId"));

    return entry === undefined ? c.json(notFound("weigh-in"), 404) : c.json(entry);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/bodyweight/:id", async (c) => {
    const userId = c.get("userId");
    const entry = await findBodyweight(c.env.DB, c.req.param("id"), userId);

    if (entry === undefined) return c.json(notFound("weigh-in"), 404);

    const body = bodyweightPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid weigh-in patch.", zodIssues(body.error.issues)), 400);

    const updated: Bodyweight = {
      ...entry,
      measured_on: body.data.measured_on ?? entry.measured_on,
      weight_kg: body.data.weight_kg ?? entry.weight_kg,
      notes: body.data.notes === undefined ? entry.notes : body.data.notes,
    };

    const saved = await updateBodyweight(c.env.DB, updated, userId);

    if (!saved) return c.json(await dateTaken(c.env.DB, updated.measured_on, userId), 409);

    return c.json(updated);
  });

  return app;
}

function bodyweightDeleteRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/bodyweight/:id", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");

    if ((await findBodyweight(c.env.DB, id, userId)) === undefined)
      return c.json(notFound("weigh-in"), 404);

    await deleteBodyweight(c.env.DB, id, userId);

    return c.json({ deleted: true, id });
  });

  return app;
}
