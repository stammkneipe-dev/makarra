import { Hono } from "hono";
import { bearerUser, mintApiToken, sha256Hex } from "../auth";
import type { ApiTokenRow } from "../db/users";
import { findApiToken, insertApiToken, listApiTokens, revokeApiToken } from "../db/users";
import { errorBody, unauthorizedBody, validationError } from "../http";
import { tokenCreateSchema, zodIssues } from "../schemas";
import type { ApiTokenInfo } from "../types";
import type { Clock } from "./training-support";
import { userApiRoutes } from "./user-api";
import { openApiDocument } from "../openapi";
import { planRoutes } from "./plans";
import { requireUser } from "./training-support";

/**
 * The token's public id is its stored SHA-256 hash: the schema has no separate
 * id column, and the digest of a 256-bit random value discloses nothing usable.
 */
function toApiTokenInfo(row: ApiTokenRow): ApiTokenInfo {
  return {
    id: row.tokenHash,
    name: row.name,
    created_at: row.createdAt,
    last_used_at: row.lastUsedAt,
    revoked_at: row.revokedAt,
  };
}

export function apiRoutes(clock: Clock): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  app.route("/", healthRoutes());
  app.route("/", tokenListRoutes());
  app.route("/", tokenCreateRoutes());
  app.route("/", tokenDeleteRoutes());

  app.route("/", userApiRoutes(clock));

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/openapi.json", requireUser, (c) => c.json(openApiDocument));

  app.use("/api/plans/*", requireUser);
  app.route("/", planRoutes());

  return app;
}

function healthRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/health", (c) => c.json({ ok: true }));

  return app;
}

function tokenListRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/tokens", async (c) => {
    const user = await bearerUser(c.env.DB, c.req.header("Authorization"));

    if (user === undefined) return c.json(unauthorizedBody(), 401);

    const tokens = await listApiTokens(c.env.DB, user.userId);

    return c.json({ tokens: tokens.map((row) => toApiTokenInfo(row)) });
  });

  return app;
}

function tokenCreateRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/tokens", async (c) => {
    const user = await bearerUser(c.env.DB, c.req.header("Authorization"));

    if (user === undefined) return c.json(unauthorizedBody(), 401);

    const body = tokenCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(
        validationError("Invalid token create body.", zodIssues(body.error.issues)),
        400,
      );

    const token = mintApiToken();
    const tokenHash = await sha256Hex(token);
    const createdAt = new Date().toISOString();
    await insertApiToken(c.env.DB, {
      tokenHash,
      userId: user.userId,
      name: body.data.name,
      createdAt,
    });

    c.header("Cache-Control", "no-store");

    return c.json(
      {
        id: tokenHash,
        name: body.data.name,
        created_at: createdAt,
        last_used_at: null,
        revoked_at: null,
        token,
      },
      201,
    );
  });

  return app;
}

function tokenDeleteRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/tokens/:id", async (c) => {
    const user = await bearerUser(c.env.DB, c.req.header("Authorization"));

    if (user === undefined) return c.json(unauthorizedBody(), 401);

    const id = c.req.param("id");
    const row = await findApiToken(c.env.DB, id, user.userId);

    if (row === undefined) return c.json(errorBody("not_found", "No such token."), 404);

    if (row.revokedAt === null) await revokeApiToken(c.env.DB, id, new Date().toISOString());

    return c.json({ deleted: true, id });
  });

  return app;
}
