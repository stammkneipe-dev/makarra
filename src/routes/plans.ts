import { Hono } from "hono";
import { planSeriesRoutes } from "./plan-series";
import { findPlan, findPlanByRequest, insertPlan, listPlans } from "../db/plans";
import { berlinToday } from "../domain/dates";
import { validationError } from "../http";
import {
  cancelPlanSchema,
  planCreateSchema,
  planListQuerySchema,
  planPatchSchema,
} from "../plan-schemas";
import { zodIssues } from "../schemas";
import {
  cancelPlan,
  deletePlanForUser,
  patchPlan,
  planCapabilities,
  startPlan,
} from "../services/plan-editing";
import { preparePlan } from "../services/plans";
import type { TrainingEnv, Clock } from "./training-support";
import { notFound } from "./training-support";

export function planRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", planListRoutes());
  app.route("/", planCreateRoutes());
  app.route("/", planItemRoutes(clock));
  app.route("/", planPatchRoutes(clock));
  app.route("/", planEditRoutes(clock));
  app.route("/", planSeriesRoutes(clock));

  return app;
}

function planEditRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/plan-editing", (c) => c.json({ plan_editing: planCapabilities() }));

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/plans/:id/start", async (c) => {
    const result = await startPlan(
      c.env.DB,
      c.req.param("id"),
      c.get("userId"),
      new Date(clock()).toISOString(),
      c.get("locale"),
    );

    if (!result.ok) return c.json(result.body, result.status);

    if (result.replay) c.header("X-Idempotent-Replay", "true");

    return c.json(result.plan);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/plans/:id/cancel", async (c) => {
    const body = cancelPlanSchema.safeParse(await c.req.json().catch(() => ({})));

    if (!body.success)
      return c.json(validationError("Invalid cancel body.", zodIssues(body.error.issues)), 400);

    const result = await cancelPlan(
      c.env.DB,
      c.req.param("id"),
      c.get("userId"),
      new Date(clock()).toISOString(),
      c.get("locale"),
      body.data.expected_started_at,
    );

    if (!result.ok) return c.json(result.body, result.status);

    if (result.replay) c.header("X-Idempotent-Replay", "true");

    return c.json(result.plan);
  });

  return app;
}

function planListRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/plans", async (c) => {
    const query = planListQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const plans = await listPlans(
      c.env.DB,
      c.get("userId"),
      query.data.from ?? null,
      query.data.to ?? null,
      c.get("locale"),
    );

    return c.json({ plans });
  });

  return app;
}

function planCreateRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/plans", async (c) => {
    const userId = c.get("userId");
    const body = planCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid plan.", zodIssues(body.error.issues)), 400);

    const requestId = body.data.client_request_id;

    const replay =
      requestId === undefined
        ? undefined
        : await findPlanByRequest(c.env.DB, requestId, userId, c.get("locale"));

    if (replay !== undefined) {
      c.header("X-Idempotent-Replay", "true");

      return c.json(replay, 200);
    }

    const prepared = await preparePlan(c.env.DB, body.data, userId);

    if (!prepared.ok) return c.json(prepared.body, prepared.status);

    await insertPlan(c.env.DB, prepared.plan);

    return c.json(await findPlan(c.env.DB, prepared.plan.id, userId, c.get("locale")), 201);
  });

  return app;
}

function planItemRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/plans/:id", async (c) => {
    const plan = await findPlan(c.env.DB, c.req.param("id"), c.get("userId"), c.get("locale"));

    return plan === undefined ? c.json(notFound("plan"), 404) : c.json(plan);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/plans/:id", async (c) => {
    const id = c.req.param("id");
    const result = await deletePlanForUser(c.env.DB, id, c.get("userId"), clock, c.get("locale"));

    return result.ok ? c.json({ deleted: true, id }) : c.json(result.body, result.status);
  });

  return app;
}

function planPatchRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/plans/:id", async (c) => {
    const body = planPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid plan patch.", zodIssues(body.error.issues)), 400);

    const now = clock();

    const result = await patchPlan(c.env.DB, c.req.param("id"), c.get("userId"), body.data, {
      now,
      today: berlinToday(now),
      locale: c.get("locale"),
    });

    return result.ok ? c.json(result.plan) : c.json(result.body, result.status);
  });

  return app;
}
