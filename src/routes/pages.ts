import { Hono } from "hono";
import {
  isSecure,
  mintApiToken,
  readCookie,
  SESSION_COOKIE,
  sessionUser,
  clearedSessionCookie,
  sha256Hex,
} from "../auth";
import { deleteSession, findApiToken, insertApiToken, revokeApiToken } from "../db/users";
import { errorBody, escapeHtml, htmlPage, validationError } from "../http";
import { tokenNameSchema, zodIssues } from "../schemas";
import { DASHBOARD_PATH } from "./login-finish";
import { loginRoutes } from "./login";
import { callbackRoutes } from "./login-callback";
import { signupRoutes } from "./signup";

function newTokenPage(token: string): string {
  // The value is shown exactly once; D1 keeps only its SHA-256 hash.
  return htmlPage(
    "Neuer API-Token",
    "<h1>Neuer API-Token</h1><p>Token einmalig kopieren:</p><code>" + escapeHtml(token) + "</code>",
  );
}

export function pageRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  app.route("/", loginRoutes());
  app.route("/", callbackRoutes());
  app.route("/", signupRoutes());
  app.route("/", sessionRoutes());
  app.route("/", tokenFormRoutes());

  return app;
}

function sessionRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/logout", async (c) => {
    const token = readCookie(c.req.raw.headers.get("Cookie"), SESSION_COOKIE);

    if (token !== undefined) await deleteSession(c.env.DB, await sha256Hex(token));

    c.header("Set-Cookie", clearedSessionCookie(isSecure(c.req.url)), { append: true });

    return c.redirect("/login");
  });

  return app;
}

function tokenFormRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/tokens", async (c) => {
    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined)
      return c.json(errorBody("unauthorized", "A session is required."), 401);

    const form = await c.req.parseBody();
    const name = tokenNameSchema.safeParse(form["name"]);

    if (!name.success)
      return c.json(validationError("Invalid token name.", zodIssues(name.error.issues)), 400);

    const token = mintApiToken();
    await insertApiToken(c.env.DB, {
      tokenHash: await sha256Hex(token),
      userId: session.userId,
      name: name.data,
      createdAt: new Date().toISOString(),
    });

    c.header("Cache-Control", "no-store");

    return c.html(newTokenPage(token));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/tokens/:id/revoke", async (c) => {
    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined)
      return c.json(errorBody("unauthorized", "A session is required."), 401);

    const id = c.req.param("id");
    const row = await findApiToken(c.env.DB, id, session.userId);

    if (row === undefined) return c.json(errorBody("not_found", "No such token."), 404);

    await revokeApiToken(c.env.DB, id, new Date().toISOString());

    return c.redirect(DASHBOARD_PATH);
  });

  return app;
}
