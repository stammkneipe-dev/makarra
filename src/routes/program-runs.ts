import { Hono } from "hono";
import { findPlan } from "../db/plans";
import { nextPlan, patchRun } from "../db/program-run-patch";
import { currentRun, findRun, listRuns } from "../db/program-runs";
import { berlinToday } from "../domain/dates";
import { errorBody, validationError } from "../http";
import { nextPlanSchema, programRunCreateSchema, programRunPatchSchema } from "../program-schemas";
import { zodIssues } from "../schemas";
import { startProgramRun } from "../services/program-runs";
import type { TrainingEnv, Clock } from "./training-support";
import { notFound } from "./training-support";

/** Program runs. /current is registered before /:id so it is not read as an id. */
export function programRunRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/program-runs", async (c) =>
    c.json({
      runs: await listRuns(c.env.DB, c.get("userId"), berlinToday(clock()), c.get("locale")),
    }),
  );

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/program-runs/current", async (c) =>
    c.json({
      run:
        (await currentRun(c.env.DB, c.get("userId"), berlinToday(clock()), c.get("locale"))) ??
        null,
    }),
  );

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/program-runs/:id", async (c) => {
    const today = berlinToday(clock());
    const run = await findRun(c.env.DB, c.req.param("id"), c.get("userId"), today, c.get("locale"));

    return run === undefined ? c.json(notFound("run"), 404) : c.json(run);
  });

  app.route("/", runStartRoutes(clock));
  app.route("/", runPatchRoutes(clock));
  app.route("/", nextPlanRoutes(clock));

  return app;
}

function runStartRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/program-runs", async (c) => {
    const body = programRunCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid program run.", zodIssues(body.error.issues)), 400);

    const started = await startProgramRun(
      c.env.DB,
      body.data,
      c.get("userId"),
      clock,
      c.get("locale"),
    );

    if (!started.ok) return c.json(started.body, started.status);

    if (started.replay) c.header("X-Idempotent-Replay", "true");

    return c.json(started.run, started.replay ? 200 : 201);
  });

  return app;
}

function runPatchRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/program-runs/:id", async (c) => {
    const userId = c.get("userId");
    const now = clock();
    const today = berlinToday(now);
    const run = await findRun(c.env.DB, c.req.param("id"), userId, today, c.get("locale"));

    if (run === undefined) return c.json(notFound("run"), 404);

    const body = programRunPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid run patch.", zodIssues(body.error.issues)), 400);

    const patch = body.data;

    const changes = {
      weekdays: patch.weekdays,
      progressive: patch.progressive,
      ended: patch.status === "ended" && run.status === "active",
      dismissed: patch.dismissed === true,
      weights: patch.exercises ?? [],
    };

    await patchRun(c.env.DB, run.id, changes, {
      userId,
      today,
      nowIso: new Date(now).toISOString(),
      locale: c.get("locale"),
    });

    return c.json(await findRun(c.env.DB, run.id, userId, today, c.get("locale")));
  });

  return app;
}

function nextPlanRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/program-runs/:id/next-plan", async (c) => {
    const userId = c.get("userId");
    const now = clock();
    const today = berlinToday(now);
    const body = nextPlanSchema.safeParse(await c.req.json().catch(() => ({})));

    if (!body.success)
      return c.json(validationError("Invalid next-plan body.", zodIssues(body.error.issues)), 400);

    const result = await nextPlan(c.env.DB, c.req.param("id"), body.data.planned_on ?? today, {
      userId,
      today,
      nowIso: new Date(now).toISOString(),
      locale: c.get("locale"),
    });

    if (result.kind === "inactive") {
      const run = await findRun(c.env.DB, c.req.param("id"), userId, today, c.get("locale"));

      return run === undefined
        ? c.json(notFound("run"), 404)
        : c.json(errorBody("conflict", "The run is not active."), 409);
    }

    return c.json(
      await findPlan(c.env.DB, result.planId, userId, c.get("locale")),
      result.kind === "created" ? 201 : 200,
    );
  });

  return app;
}
