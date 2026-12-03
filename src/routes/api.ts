import { Hono } from "hono";
import { createApiToken, revokeUserApiToken, userApiTokens } from "../api-keys";
import { errorBody, unavailableBody, validationError } from "../http";
import { identityGate } from "../identity-gate";
import { tokenCreateSchema, zodIssues } from "../schemas";
import type { Clock, TrainingEnv } from "./training-support";
import { userApiRoutes } from "./user-api";
import { openApiDocument } from "../openapi";
import { planningRoutes } from "./planning";
import { shareRoutes } from "./shares";
import { requireUser } from "./training-support";

export function apiRoutes(clock: Clock): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  app.route("/", healthRoutes());
  app.route("/", tokenListRoutes());
  app.route("/", tokenCreateRoutes());
  app.route("/", tokenDeleteRoutes());

  app.route("/", userApiRoutes(clock));

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/openapi.json", requireUser, (c) => c.json(openApiDocument));

  app.route("/", planningRoutes(clock));
  app.route("/", shareRoutes(clock));

  return app;
}

function healthRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/health", (c) => c.json({ ok: true }));

  return app;
}

function tokenListRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/tokens", requireUser, async (c) => {
    // Without the gate only the ft_ tokens are known; the list stays usable for revoking them.
    const list = await userApiTokens(c.env.DB, identityGate(c.env), c.get("userId"));

    return c.json({ tokens: list.tokens });
  });

  return app;
}

function tokenCreateRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/tokens", requireUser, async (c) => {
    const body = tokenCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(
        validationError("Invalid token create body.", zodIssues(body.error.issues)),
        400,
      );

    const created = await createApiToken(identityGate(c.env), c.get("userId"), body.data.name);

    if (created.kind === "unavailable") return c.json(unavailableBody(), 503);

    c.header("Cache-Control", "no-store");

    return c.json(created.value, 201);
  });

  return app;
}

function tokenDeleteRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/tokens/:id", requireUser, async (c) => {
    const id = c.req.param("id");
    const outcome = await revokeUserApiToken(c.env.DB, identityGate(c.env), c.get("userId"), id);

    if (outcome === "not_found") return c.json(errorBody("not_found", "No such token."), 404);

    if (outcome === "unavailable") return c.json(unavailableBody(), 503);

    return c.json({ deleted: true, id });
  });

  return app;
}
