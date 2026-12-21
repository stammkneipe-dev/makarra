import { Hono } from "hono";
import { connectionRoutes } from "./connections";
import { exportPageRoutes } from "./export-page";

/** The browser dashboard pages: the account overview and the data export. */
export function dashboardPageRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  app.route("/", connectionRoutes());
  app.route("/", exportPageRoutes());

  return app;
}
