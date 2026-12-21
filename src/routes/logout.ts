import { Hono } from "hono";
import { clearedSessionCookie, isSecure, readCookie, SESSION_COOKIE, sha256Hex } from "../auth";
import { deleteSession } from "../db/users";

/** The one logout: delete the session row and clear its cookie. */
export function logoutRoutes(): Hono<{ Bindings: Env }> {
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
