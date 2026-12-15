import { Hono } from "hono";
import { isSecure, readCookie, SESSION_COOKIE, clearedSessionCookie, sha256Hex } from "../auth";
import { deleteSession } from "../db/users";
import { loginRoutes } from "./login";
import { importRoutes } from "./import";
import { callbackRoutes } from "./login-callback";
import { shareAcceptRoutes } from "./share-accept";
import { trainerRoutes } from "./trainer-pages";
import { signupRoutes } from "./signup";
import { tokenFormRoutes } from "./token-forms";

export function pageRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  app.route("/", loginRoutes());
  app.route("/", callbackRoutes());
  app.route("/", signupRoutes());
  app.route("/", sessionRoutes());
  app.route("/", tokenFormRoutes());
  app.route("/", shareAcceptRoutes());
  app.route("/", importRoutes());
  app.route("/", trainerRoutes());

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
