import { Hono } from "hono";
import { bodyLimited, clientVersionGate, securityHeaders, unexpectedFailure } from "./app-boundary";
import { apiRoutes } from "./routes/api";
import { appLoginRoutes } from "./routes/app-login";
import { dashboardPageRoutes } from "./routes/dashboard-pages";
import { entitlementRoutes } from "./routes/entitlement";
import { oauthAuthorizeRoutes } from "./routes/oauth-authorize";
import { pageRoutes } from "./routes/pages";
import { siteFallback, siteRoutes } from "./routes/site";
import type { Clock } from "./services/training";

export function createApp(clock: Clock = Date.now): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  app.onError(unexpectedFailure);
  app.use(bodyLimited);
  app.use(clientVersionGate());
  app.use(securityHeaders);

  app.route("/", siteRoutes());
  app.route("/", pageRoutes());
  app.route("/", appLoginRoutes());
  app.route("/", dashboardPageRoutes());
  app.route("/", oauthAuthorizeRoutes());
  app.route("/", apiRoutes(clock));
  app.route("/", entitlementRoutes());

  // The last route: canonical-slash redirect, API 404, HTML 404.
  app.all("*", siteFallback);

  return app;
}
