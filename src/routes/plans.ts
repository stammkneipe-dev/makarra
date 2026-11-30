import { Hono } from "hono";
import type { z } from "zod";
import { findExercise } from "../db/exercises";
import type { NewPlan } from "../db/plans";
import {
  deletePlan,
  findPlan,
  findPlanByRequest,
  insertPlan,
  listPlans,
  updatePlan,
} from "../db/plans";
import { findSession } from "../db/sessions";
import { validationError } from "../http";
import { planCreateSchema, planListQuerySchema, planPatchSchema } from "../plan-schemas";
import { zodIssues } from "../schemas";
import type { AttachRefusal, TrainingEnv } from "./training-support";
import { attachRefusal, notFound } from "./training-support";

type PlanCreate = z.infer<typeof planCreateSchema>;

type PlanPatch = z.infer<typeof planPatchSchema>;

export function planRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", planListRoutes());
  app.route("/", planCreateRoutes());
  app.route("/", planItemRoutes());
  app.route("/", planPatchRoutes());

  return app;
}

/** The first planned exercise that cannot be attached: unknown, another user's, or a bike exercise. */
async function planRefusal(
  db: Readonly<D1Database>,
  body: Readonly<PlanCreate>,
  userId: string,
): Promise<AttachRefusal | undefined> {
  const ids = [...new Set(body.exercises.map((entry) => entry.exercise_id))];
  const exercises = await Promise.all(ids.map((id) => findExercise(db, id, userId)));

  for (const [index, id] of ids.entries()) {
    const refusal = attachRefusal(exercises[index], id);

    if (refusal !== undefined) return refusal;
  }

  return undefined;
}

function newPlan(body: Readonly<PlanCreate>, userId: string): NewPlan {
  return {
    id: crypto.randomUUID(),
    userId,
    clientRequestId: body.client_request_id ?? null,
    plannedOn: body.planned_on,
    title: body.title,
    notes: body.notes ?? null,
    exercises: body.exercises,
    nowIso: new Date().toISOString(),
  };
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
      requestId === undefined ? undefined : await findPlanByRequest(c.env.DB, requestId, userId);

    if (replay !== undefined) {
      c.header("X-Idempotent-Replay", "true");

      return c.json(replay, 200);
    }

    const refusal = await planRefusal(c.env.DB, body.data, userId);

    if (refusal !== undefined) return c.json(refusal.body, refusal.status);

    const plan = newPlan(body.data, userId);
    await insertPlan(c.env.DB, plan);

    return c.json(await findPlan(c.env.DB, plan.id, userId), 201);
  });

  return app;
}

/** A linked session must be the user's own strength session. */
async function sessionRefusal(
  db: Readonly<D1Database>,
  sessionId: string,
  userId: string,
): Promise<string | undefined> {
  const session = await findSession(db, sessionId, userId);

  if (session === undefined) return "No such session.";

  return session.type === "strength" ? undefined : "A plan can only link a strength session.";
}

function planItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/plans/:id", async (c) => {
    const plan = await findPlan(c.env.DB, c.req.param("id"), c.get("userId"));

    return plan === undefined ? c.json(notFound("plan"), 404) : c.json(plan);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/plans/:id", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");

    if ((await findPlan(c.env.DB, id, userId)) === undefined) return c.json(notFound("plan"), 404);

    await deletePlan(c.env.DB, id, userId);

    return c.json({ deleted: true, id });
  });

  return app;
}

function planPatchRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/plans/:id", async (c) => {
    const userId = c.get("userId");
    const plan = await findPlan(c.env.DB, c.req.param("id"), userId);

    if (plan === undefined) return c.json(notFound("plan"), 404);

    const body = planPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid plan patch.", zodIssues(body.error.issues)), 400);

    const patch: PlanPatch = body.data;
    const sessionId = patch.session_id === undefined ? plan.session_id : patch.session_id;

    const refused =
      sessionId === null || sessionId === plan.session_id
        ? undefined
        : await sessionRefusal(c.env.DB, sessionId, userId);

    if (refused !== undefined)
      return c.json(validationError(refused, [{ path: "session_id", message: refused }]), 400);

    await updatePlan(
      c.env.DB,
      plan.id,
      userId,
      {
        planned_on: patch.planned_on ?? plan.planned_on,
        title: patch.title ?? plan.title,
        notes: patch.notes === undefined ? plan.notes : patch.notes,
        status: patch.status ?? plan.status,
        session_id: sessionId,
      },
      new Date().toISOString(),
    );

    return c.json(await findPlan(c.env.DB, plan.id, userId));
  });

  return app;
}
