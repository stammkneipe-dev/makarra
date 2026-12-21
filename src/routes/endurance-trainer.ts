import { Hono, type Context } from "hono";
import {
  endurancePlanCreateSchema,
  endurancePlanDeleteQuerySchema,
  endurancePlanListQuerySchema,
  endurancePlanUpdateSchema,
} from "../endurance-plan-schemas";
import { enduranceRecipeSchema } from "../endurance-recipe-schemas";
import { validationError } from "../http";
import { identityGate } from "../identity-gate";
import { zodIssues } from "../schemas";
import type {
  TrainerEnduranceCommand,
  TrainerEnduranceResult,
  TrainerEnduranceValue,
} from "../services/trainer-endurance";
import { trainerEndurancePlans } from "../services/trainer-endurance";
import type { Clock, TrainingEnv } from "./training-support";

const API_ROOT = "/api/users/:ownerId/endurance-plans";
const WEB_ROOT = "/trainer/:ownerId/endurance-plans";

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
function contextOf(c: Context<TrainingEnv>, clock: Clock) {
  return {
    db: c.env.DB,
    gate: identityGate(c.env),
    userId: c.get("userId"),
    nowIso: new Date(clock()).toISOString(),
  };
}

function run(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  c: Context<TrainingEnv>,
  command: Readonly<TrainerEnduranceCommand>,
  clock: Clock,
): Promise<TrainerEnduranceResult> {
  return trainerEndurancePlans(contextOf(c, clock), c.req.param("ownerId") ?? "", command);
}

function apiBody(value: Readonly<TrainerEnduranceValue>) {
  if (value.kind === "list") return { endurance_plans: value.plans };

  if (value.kind === "plan") return value.plan;

  if (value.kind === "deleted") return { deleted: true, id: value.id };

  return value.summary;
}

/** The JSON API a trainer bot uses; the bearer token's user must hold the plans grant. */
export function enduranceTrainerApiRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", apiCollectionRoutes(clock));
  app.route("/", apiItemRoutes(clock));

  return app;
}

function apiCollectionRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get(API_ROOT, async (c) => {
    const query = endurancePlanListQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const result = await run(
      c,
      { kind: "list", from: query.data.from ?? null, to: query.data.to ?? null },
      clock,
    );

    return result.ok
      ? c.json(apiBody(result.value), result.status)
      : c.json(result.body, result.status);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(API_ROOT, async (c) => {
    const body = endurancePlanCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid endurance plan.", zodIssues(body.error.issues)), 400);

    const result = await run(c, { kind: "create", body: body.data }, clock);

    return result.ok
      ? c.json(apiBody(result.value), result.status)
      : c.json(result.body, result.status);
  });

  return app;
}

function apiItemRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get(API_ROOT + "/:id", async (c) => {
    const result = await run(c, { kind: "read", id: c.req.param("id") ?? "" }, clock);

    return result.ok
      ? c.json(apiBody(result.value), result.status)
      : c.json(result.body, result.status);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.put(API_ROOT + "/:id", async (c) => {
    const body = endurancePlanUpdateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid endurance plan.", zodIssues(body.error.issues)), 400);

    const result = await run(
      c,
      { kind: "update", id: c.req.param("id") ?? "", body: body.data },
      clock,
    );

    return result.ok
      ? c.json(apiBody(result.value), result.status)
      : c.json(result.body, result.status);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.delete(API_ROOT + "/:id", async (c) => {
    const query = endurancePlanDeleteQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const result = await run(
      c,
      { kind: "delete", id: c.req.param("id") ?? "", revision: query.data.revision },
      clock,
    );

    return result.ok
      ? c.json(apiBody(result.value), result.status)
      : c.json(result.body, result.status);
  });

  return app;
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
function webReply(c: Context<TrainingEnv>, result: Readonly<TrainerEnduranceResult>) {
  if (!result.ok) return c.json({ ok: false, error: result.body.error }, result.status);

  if (result.value.kind === "plan")
    return c.json({ ok: true, plan: result.value.plan }, result.status);

  if (result.value.kind === "summary")
    return c.json({ ok: true, summary: result.value.summary }, result.status);

  if (result.value.kind === "deleted")
    return c.json({ ok: true, deleted: true, id: result.value.id }, result.status);

  return c.json({ ok: true, endurance_plans: result.value.plans }, result.status);
}

/** The trainer studio's own session routes; the page already passed the plans grant. */
export function enduranceTrainerWebRoutes(clock: Clock = Date.now): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", webCreateRoutes(clock));
  app.route("/", webItemRoutes(clock));

  return app;
}

function webCreateRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(WEB_ROOT, async (c) => {
    const body = endurancePlanCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid endurance plan.", zodIssues(body.error.issues)), 400);

    return webReply(c, await run(c, { kind: "create", body: body.data }, clock));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(WEB_ROOT + "/preview", async (c) => {
    const body = enduranceRecipeSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid recipe.", zodIssues(body.error.issues)), 400);

    return webReply(c, await run(c, { kind: "preview", recipe: body.data }, clock));
  });

  return app;
}

function webItemRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.put(WEB_ROOT + "/:id", async (c) => {
    const body = endurancePlanUpdateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid endurance plan.", zodIssues(body.error.issues)), 400);

    return webReply(
      c,
      await run(c, { kind: "update", id: c.req.param("id") ?? "", body: body.data }, clock),
    );
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.delete(WEB_ROOT + "/:id", async (c) => {
    const query = endurancePlanDeleteQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    return webReply(
      c,
      await run(
        c,
        { kind: "delete", id: c.req.param("id") ?? "", revision: query.data.revision },
        clock,
      ),
    );
  });

  return app;
}
