import { Hono, type Context } from "hono";
import { errorBody, htmlResponse, unavailableBody, validationError } from "../http";
import { identityGate } from "../identity-gate";
import { coachPatchSchema, planCreateSchema, planListQuerySchema } from "../plan-schemas";
import { coachPlans } from "../services/coach-plans";
import { decisionPage } from "../dashboard/trainer";
import { zodIssues } from "../schemas";
import type { Clock, TrainingEnv } from "./training-support";
import { berlinToday } from "../domain/dates";

const ROOT = "/api/users/:ownerId/plans";

const invalid = validationError("Invalid plan.", []);

/** What the web editor asked for: a JSON reply and the raw inputs it may need back. */
export type WebReply = {
  readonly json?: boolean;
  readonly submitted?: Readonly<Record<string, string>>;
};

type CoachResult = Awaited<ReturnType<typeof coachPlans>>;

type CoachFailure = Extract<CoachResult, { readonly ok: false }>;

function webFailure(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  c: Context<TrainingEnv>,
  result: Readonly<CoachFailure>,
  reply: Readonly<WebReply>,
) {
  if (reply.json !== true)
    return htmlResponse(
      decisionPage(result.status === 503 ? "Dienst nicht erreichbar." : "Plan nicht verfügbar."),
      result.status,
    );

  const error =
    "details" in result && result.details !== undefined
      ? { code: result.code, message: result.message, details: result.details }
      : { code: result.code, message: result.message };

  return c.json({ ok: false, error, submitted: reply.submitted ?? {} }, result.status);
}

function failure(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  c: Context<TrainingEnv>,
  result: Readonly<CoachFailure>,
  web: boolean,
  reply: Readonly<WebReply>,
) {
  if (web) return webFailure(c, result, reply);

  return c.json(
    result.code === "unavailable" ? unavailableBody() : errorBody(result.code, result.message),
    result.status,
  );
}

export async function run(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  c: Context<TrainingEnv>,
  command: Parameters<typeof coachPlans>[2],
  clock: Clock,
  reply: Readonly<WebReply> = {},
) {
  const owner = c.req.param("ownerId") ?? "";
  const web = c.req.path.startsWith("/trainer/");

  const result = await coachPlans(
    {
      db: c.env.DB,
      userId: c.get("userId"),
      gate: identityGate(c.env),
      locale: c.get("locale"),
      today: berlinToday(clock()),
      now: clock,
    },
    owner,
    command,
  );

  if (!result.ok) return failure(c, result, web, reply);
  const redirect = "/trainer/" + encodeURIComponent(owner);

  if (web && reply.json === true)
    return c.json({ ok: true, plan: result.value, redirect }, result.status);

  return web ? c.redirect(redirect, 303) : c.json(result.value, result.status);
}

export function coachPlanRoutes(clock: Clock) {
  const app = new Hono<TrainingEnv>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get(ROOT, (c) => {
    const query = planListQuerySchema.safeParse(c.req.query());

    return query.success
      ? run(c, { kind: "list", query: query.data }, clock)
      : c.json(invalid, 400);
  });
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(ROOT, async (c) => {
    const body = planCreateSchema.safeParse(await c.req.json().catch(() => {}));

    return body.success
      ? run(c, { kind: "create", body: body.data }, clock)
      : c.json(validationError("Invalid plan.", zodIssues(body.error.issues)), 400);
  });
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.patch(ROOT + "/:id", async (c) => {
    const patch = coachPatchSchema.safeParse(await c.req.json().catch(() => {}));

    return patch.success
      ? run(c, { kind: "patch", id: c.req.param("id") ?? "", patch: patch.data }, clock)
      : c.json(invalid, 400);
  });
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.delete(`${ROOT}/:id`, (c) => run(c, { kind: "delete", id: c.req.param("id") }, clock));

  return app;
}
