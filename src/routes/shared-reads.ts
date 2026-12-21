import { Hono } from "hono";
import { listBodyweight } from "../db/bodyweight";
import { trainerApiRoutes } from "./trainer-api";
import { findSession, listSessions } from "../db/sessions";
import { validationError } from "../http";
import {
  listQuerySchema,
  sessionListQuerySchema,
  trendQuerySchema,
  weeksQuerySchema,
  zodIssues,
} from "../schemas";
import { bodyweightTrendFor } from "../services/bodyweight";
import type { SharedEnv } from "./share-guard";
import { requireShare } from "./share-guard";
import { weekStatsFor } from "../services/stats";
import type { Clock } from "./training-support";
import { requireUser, notFound } from "./training-support";

/** Read-only views of another user's training log and bodyweight, behind a Keto share (#81). */
export function sharedReadRoutes(clock: Clock): Hono<SharedEnv> {
  const app = new Hono<SharedEnv>();

  app.use("/api/users/*", requireUser);
  app.route("/", trainerApiRoutes(clock));
  app.use("/api/users/:ownerId/sessions", requireShare("training"));
  app.use("/api/users/:ownerId/sessions/*", requireShare("training"));
  app.use("/api/users/:ownerId/stats/*", requireShare("training"));
  app.use("/api/users/:ownerId/bodyweight", requireShare("bodyweight"));
  app.use("/api/users/:ownerId/bodyweight/*", requireShare("bodyweight"));

  app.route("/", sharedTrainingRoutes(clock));
  app.route("/", sharedBodyweightRoutes(clock));

  return app;
}

function sharedTrainingRoutes(clock: Clock): Hono<SharedEnv> {
  const app = new Hono<SharedEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/users/:ownerId/sessions", async (c) => {
    const query = sessionListQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    return c.json({
      sessions: await listSessions(c.env.DB, c.get("ownerId"), query.data, c.get("locale")),
    });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/users/:ownerId/sessions/:id", async (c) => {
    const session = await findSession(
      c.env.DB,
      c.req.param("id"),
      c.get("ownerId"),
      c.get("locale"),
    );

    return session === undefined ? c.json(notFound("session"), 404) : c.json(session);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/users/:ownerId/stats/weeks", async (c) => {
    const query = weeksQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const stats = await weekStatsFor(c.env.DB, c.get("ownerId"), clock(), query.data);

    return stats === undefined ? c.json(notFound("profile"), 404) : c.json(stats);
  });

  return app;
}

function sharedBodyweightRoutes(clock: Clock): Hono<SharedEnv> {
  const app = new Hono<SharedEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/users/:ownerId/bodyweight/trend", async (c) => {
    const query = trendQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    return c.json(await bodyweightTrendFor(c.env.DB, c.get("ownerId"), clock(), query.data.weeks));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/users/:ownerId/bodyweight", async (c) => {
    const query = listQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    return c.json({ entries: await listBodyweight(c.env.DB, c.get("ownerId"), query.data.limit) });
  });

  return app;
}
