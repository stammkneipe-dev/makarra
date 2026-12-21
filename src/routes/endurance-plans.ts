import { Hono } from "hono";
import {
  deleteEndurancePlan,
  endurancePlanRevision,
  findEndurancePlan,
  listEndurancePlans,
  updateEndurancePlan,
} from "../db/endurance-plans";
import {
  endurancePlanCreateSchema,
  endurancePlanDeleteQuerySchema,
  endurancePlanListQuerySchema,
  endurancePlanUpdateSchema,
} from "../endurance-plan-schemas";
import { errorBody, validationError } from "../http";
import {
  createEnduranceDraft,
  recipeRefusal,
  requestReused,
  staleConflict,
  unsupportedVersion,
  withSummary,
} from "../services/endurance-plans";
import { notFound } from "../services/training";
import { zodIssues } from "../schemas";
import type { Clock, TrainingEnv } from "./training-support";

/**
 * Private endurance drafts (T2): the owner comes from the bearer token, the recipe is the only
 * source of discipline and version. No trainer, share or session routes here.
 */
export function endurancePlanRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", endurancePlanListRoutes());
  app.route("/", endurancePlanCreateRoutes(clock));
  app.route("/", endurancePlanReadRoutes());
  app.route("/", endurancePlanUpdateRoutes(clock));
  app.route("/", endurancePlanDeleteRoutes());

  return app;
}

function endurancePlanListRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/endurance-plans", async (c) => {
    const query = endurancePlanListQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const plans = await listEndurancePlans(
      c.env.DB,
      c.get("userId"),
      query.data.from ?? null,
      query.data.to ?? null,
    );

    return c.json({ endurance_plans: plans });
  });

  return app;
}

function endurancePlanCreateRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/endurance-plans", async (c) => {
    const body = endurancePlanCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid endurance plan.", zodIssues(body.error.issues)), 400);

    const refusal = recipeRefusal(body.data.recipe);

    if (refusal !== undefined) return c.json(refusal, 400);

    const result = await createEnduranceDraft(
      c.env.DB,
      c.get("userId"),
      body.data,
      new Date(clock()).toISOString(),
    );

    if (result.kind === "created") return c.json(withSummary(result.plan), 201);

    if (result.kind === "replay") {
      c.header("X-Idempotent-Replay", "true");

      return c.json(withSummary(result.plan), 200);
    }

    if (result.kind === "reused") return c.json(requestReused(result.id), 409);

    if (result.kind === "unsupported")
      return c.json(unsupportedVersion(result.id, result.version), 409);

    return c.json(errorBody("conflict", "The draft could not be stored."), 409);
  });

  return app;
}

function endurancePlanReadRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/endurance-plans/:id", async (c) => {
    const read = await findEndurancePlan(c.env.DB, c.req.param("id"), c.get("userId"));

    if (read === undefined) return c.json(notFound("endurance plan"), 404);

    if (!read.ok) return c.json(unsupportedVersion(read.id, read.version), 409);

    return c.json(withSummary(read.plan));
  });

  return app;
}

function endurancePlanUpdateRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.put("/api/endurance-plans/:id", async (c) => {
    const id = c.req.param("id");
    const userId = c.get("userId");
    const body = endurancePlanUpdateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid endurance plan.", zodIssues(body.error.issues)), 400);

    const refusal = recipeRefusal(body.data.recipe);

    if (refusal !== undefined) return c.json(refusal, 400);

    const updated = await updateEndurancePlan(c.env.DB, {
      id,
      userId,
      revision: body.data.revision,
      write: {
        planned_on: body.data.planned_on,
        title: body.data.title,
        notes: body.data.notes ?? null,
        recipe: body.data.recipe,
      },
      nowIso: new Date(clock()).toISOString(),
    });

    if (updated !== undefined) return c.json(withSummary(updated));

    const current = await endurancePlanRevision(c.env.DB, id, userId);

    if (current === undefined) return c.json(notFound("endurance plan"), 404);

    return c.json(staleConflict(id, current), 409);
  });

  return app;
}

function endurancePlanDeleteRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/endurance-plans/:id", async (c) => {
    const id = c.req.param("id");
    const userId = c.get("userId");
    const query = endurancePlanDeleteQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(
        validationError("A positive revision is required.", zodIssues(query.error.issues)),
        400,
      );

    if (await deleteEndurancePlan(c.env.DB, id, userId, query.data.revision)) {
      return c.json({ deleted: true, id });
    }

    const current = await endurancePlanRevision(c.env.DB, id, userId);

    if (current === undefined) return c.json(notFound("endurance plan"), 404);

    return c.json(staleConflict(id, current), 409);
  });

  return app;
}
