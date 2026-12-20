import { Hono } from "hono";
import type { z } from "zod";
import {
  deletePlan,
  findPlan,
  findPlanByRequest,
  insertPlan,
  listPlans,
  updatePlan,
} from "../db/plans";
import { movePlan, replacePlanExercises } from "../db/plan-edit";
import { startedConflict, staleConflict } from "../db/plan-edits";
import { berlinToday } from "../domain/dates";
import type { Locale } from "../domain/locale";
import { validationError } from "../http";
import { planCreateSchema, planListQuerySchema, planPatchSchema } from "../plan-schemas";
import { zodIssues } from "../schemas";
import {
  bodyStatus,
  cancelPlan,
  moveRefusal,
  planCapabilities,
  startPlan,
} from "../services/plan-editing";
import { prepareExercises, preparePlan } from "../services/plans";
import { afterProgramPlan } from "../services/program-runs";
import type { TrainingEnv, Clock } from "./training-support";
import { notFound, sessionRefusal } from "./training-support";

type PlanPatch = z.infer<typeof planPatchSchema>;

export function planRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", planListRoutes());
  app.route("/", planCreateRoutes());
  app.route("/", planItemRoutes(clock));
  app.route("/", planPatchRoutes(clock));
  app.route("/", planEditRoutes(clock));

  return app;
}

function planEditRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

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
    const result = await cancelPlan(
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
    const userId = c.get("userId");
    const id = c.req.param("id");
    const plan = await findPlan(c.env.DB, id, userId, c.get("locale"));

    if (plan === undefined) return c.json(notFound("plan"), 404);
    if (plan.started_at !== null) return c.json(startedConflict(id), 409);

    const deleted = await deletePlan(c.env.DB, id, userId);

    // The start signal may have landed between the read and the delete.
    if (!deleted) return c.json(startedConflict(id), 409);

    await afterProgramPlan(
      c.env.DB,
      plan,
      { status: "deleted", sessionId: null, swapped: [] },
      userId,
      clock,
      c.get("locale"),
    );

    return c.json({ deleted: true, id });
  });

  return app;
}

/** The 400 for a session_id that is not the user's strength session, or undefined when it is fine. */
async function refusedSession(
  db: Readonly<D1Database>,
  sessionId: string | null,
  planSessionId: string | null,
  userId: string,
  locale: Locale,
): Promise<ReturnType<typeof validationError> | undefined> {
  if (sessionId === null || sessionId === planSessionId) return undefined;

  const refused = await sessionRefusal(db, sessionId, userId, locale);

  return refused === undefined
    ? undefined
    : validationError(refused, [{ path: "session_id", message: refused }]);
}

type PlanStatus = "planned" | "done" | "skipped";

/** The stored fields a PATCH writes: omitted keys keep the plan's value, session_id is already resolved. */
function patchFields(
  plan: Readonly<{ planned_on: string; title: string; notes: string | null; status: PlanStatus }>,
  patch: Readonly<{
    planned_on?: string | undefined;
    title?: string | undefined;
    notes?: string | null | undefined;
    status?: PlanStatus | undefined;
  }>,
  sessionId: string | null,
) {
  return {
    planned_on: patch.planned_on ?? plan.planned_on,
    title: patch.title ?? plan.title,
    notes: patch.notes === undefined ? plan.notes : patch.notes,
    status: patch.status ?? plan.status,
    session_id: sessionId,
  };
}

function planPatchRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/plans/:id", async (c) => {
    const userId = c.get("userId");
    const locale = c.get("locale");
    const plan = await findPlan(c.env.DB, c.req.param("id"), userId, locale);

    if (plan === undefined) return c.json(notFound("plan"), 404);

    const body = planPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid plan patch.", zodIssues(body.error.issues)), 400);

    const patch: PlanPatch = body.data;
    const expected = patch.expected_updated_at ?? null;

    if (expected !== null && expected !== plan.updated_at) return c.json(staleConflict(plan.id), 409);

    const targetOn = patch.planned_on ?? plan.planned_on;
    const moves = targetOn !== plan.planned_on;
    const editsExercises = patch.exercises !== undefined;

    if ((moves || editsExercises) && plan.started_at !== null)
      return c.json(startedConflict(plan.id), 409);

    if (editsExercises && plan.status !== "planned")
      return c.json(
        {
          error: {
            code: "conflict",
            message: "Only a planned unit can be changed this way.",
            details: { id: plan.id, reason: "not_planned" },
          },
        },
        409,
      );

    if (moves) {
      const refused = await moveRefusal(c.env.DB, plan, targetOn, berlinToday(clock()));

      if (refused !== undefined) return c.json(refused, bodyStatus(refused));
    }

    const sessionId = patch.session_id === undefined ? plan.session_id : patch.session_id;

    const refused = await refusedSession(
      c.env.DB,
      sessionId,
      plan.session_id,
      userId,
      locale,
    );

    if (refused !== undefined) return c.json(refused, 400);

    const fields = patchFields(plan, patch, sessionId);
    const nowIso = new Date(clock()).toISOString();

    let written: boolean;

    if (editsExercises) {
      const prepared = await prepareExercises(c.env.DB, patch.exercises ?? [], userId);

      if (!prepared.ok) return c.json(prepared.body, prepared.status);

      written = await replacePlanExercises(
        c.env.DB,
        plan.id,
        userId,
        fields,
        prepared.exercises,
        nowIso,
        expected,
      );
    } else if (moves) {
      written = await movePlan(c.env.DB, plan.id, userId, fields, nowIso, expected);
    } else {
      written = await updatePlan(c.env.DB, plan.id, userId, fields, nowIso, {
        expectedRevision: expected,
      });
    }

    if (!written) {
      const current = await findPlan(c.env.DB, plan.id, userId, locale);

      return c.json(
        current?.started_at !== null && current?.started_at !== undefined
          ? startedConflict(plan.id)
          : staleConflict(plan.id),
        409,
      );
    }

    await afterProgramPlan(
      c.env.DB,
      plan,
      { status: fields.status, sessionId, swapped: patch.swapped_exercise_ids ?? [] },
      userId,
      clock,
      locale,
    );

    return c.json(await findPlan(c.env.DB, plan.id, userId, locale));
  });

  return app;
}
