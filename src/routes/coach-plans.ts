import { Hono, type Context } from "hono";
import { z } from "zod";
import { errorBody, htmlResponse, unavailableBody, validationError } from "../http";
import { identityGate } from "../identity-gate";
import { coachPatchSchema, planCreateSchema, planListQuerySchema } from "../plan-schemas";
import { coachPlans } from "../services/coach-plans";
import { decisionPage } from "../dashboard/trainer";
import { zodIssues } from "../schemas";
import type { Clock, TrainingEnv } from "./training-support";
import { berlinToday } from "../domain/dates";

const ROOT = "/api/users/:ownerId/plans";

const formSchema = z.object({
  title: z.string(),
  planned_on: z.string(),
  exercise_id: z.string(),
  reps: z.coerce.number(),
  weight: z.coerce.number(),
  sets: z.coerce.number().int().min(1).max(20),
});

const invalid = validationError("Invalid plan.", []);

async function run(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  c: Context<TrainingEnv>,
  command: Parameters<typeof coachPlans>[2],
  today: string,
) {
  const owner = c.req.param("ownerId") ?? "";
  const web = c.req.path.startsWith("/trainer/");

  const result = await coachPlans(
    {
      db: c.env.DB,
      userId: c.get("userId"),
      gate: identityGate(c.env),
      locale: c.get("locale"),
      today,
    },
    owner,
    command,
  );

  if (!result.ok) {
    if (web)
      return htmlResponse(
        decisionPage(result.status === 503 ? "Dienst nicht erreichbar." : "Plan nicht verfügbar."),
        result.status,
      );

    return c.json(
      result.code === "unavailable" ? unavailableBody() : errorBody(result.code, result.message),
      result.status,
    );
  }

  return web
    ? c.redirect("/trainer/" + encodeURIComponent(owner), 303)
    : c.json(result.value, result.status);
}

export function coachPlanRoutes(clock: Clock) {
  const app = new Hono<TrainingEnv>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get(ROOT, (c) => {
    const query = planListQuerySchema.safeParse(c.req.query());

    return query.success
      ? run(c, { kind: "list", query: query.data }, berlinToday(clock()))
      : c.json(invalid, 400);
  });
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(ROOT, async (c) => {
    const body = planCreateSchema.safeParse(await c.req.json().catch(() => {}));

    return body.success
      ? run(c, { kind: "create", body: body.data }, berlinToday(clock()))
      : c.json(validationError("Invalid plan.", zodIssues(body.error.issues)), 400);
  });
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.patch(ROOT + "/:id", async (c) => {
    const patch = coachPatchSchema.safeParse(await c.req.json().catch(() => {}));

    return patch.success
      ? run(
          c,
          { kind: "patch", id: c.req.param("id") ?? "", patch: patch.data },
          berlinToday(clock()),
        )
      : c.json(invalid, 400);
  });
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.delete(`${ROOT}/:id`, (c) =>
    run(c, { kind: "delete", id: c.req.param("id") }, berlinToday(clock())),
  );

  return app;
}

export function coachForms(clock: Clock = Date.now) {
  const app = new Hono<TrainingEnv>();
  const path = "/trainer/:ownerId/plans";
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(path, async (c) => {
    const form = formSchema.safeParse(await c.req.parseBody());

    if (!form.success) return htmlResponse(decisionPage("Bitte prüfe deine Eingaben."), 400);
    const { title, planned_on, exercise_id, sets, reps, weight } = form.data;

    const body = planCreateSchema.safeParse({
      title,
      planned_on,
      exercises: [
        { exercise_id, sets: Array.from({ length: sets }, () => ({ reps, weight_kg: weight })) },
      ],
    });

    return body.success
      ? run(c, { kind: "create", body: body.data }, berlinToday(clock()))
      : htmlResponse(decisionPage("Bitte prüfe deine Eingaben."), 400);
  });
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(path + "/:id", async (c) => {
    const patch = coachPatchSchema.safeParse(await c.req.parseBody());

    return patch.success
      ? run(
          c,
          { kind: "patch", id: c.req.param("id") ?? "", patch: patch.data },
          berlinToday(clock()),
        )
      : htmlResponse(decisionPage("Bitte prüfe deine Eingaben."), 400);
  });
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post(`${path}/:id/delete`, (c) =>
    run(c, { kind: "delete", id: c.req.param("id") }, berlinToday(clock())),
  );

  return app;
}
