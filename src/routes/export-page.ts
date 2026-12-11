import { Hono } from "hono";
import { isSecure, sessionUser } from "../auth";
import { accountExport } from "../db/account-export";
import { requestLocale } from "../domain/locale";
import { EXPORT_PATH, exportReturnCookie } from "../export-cookie";
import { EXPORT_RETRY_AFTER_SECONDS, exportRefusal } from "./export-limit";

/**
 * The browser download of the account export. The app opens this page in Safari, which has no
 * session yet, so a signed-out visitor goes through /login and comes back here.
 */
export function exportPageRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get(EXPORT_PATH, async (c) => {
    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined) {
      c.header("Set-Cookie", exportReturnCookie(isSecure(c.req.url)));

      return c.redirect("/login");
    }

    const refusal = await exportRefusal(c.env.EXPORT_LIMIT, session.userId);

    if (refusal !== undefined) {
      c.header("Retry-After", EXPORT_RETRY_AFTER_SECONDS);

      return c.json(refusal, 429);
    }

    const locale = requestLocale(c.req.query("locale"), c.req.header("Accept-Language"));

    c.header("Vary", "Accept-Language");

    const document = await accountExport(c.env.DB, session.userId, locale);

    if (document === undefined) return c.redirect("/login");

    const day = new Date().toISOString().slice(0, 10);

    c.header("Cache-Control", "no-store");
    c.header("Content-Disposition", `attachment; filename="makarra-export-${day}.json"`);

    return c.json(document);
  });

  return app;
}
