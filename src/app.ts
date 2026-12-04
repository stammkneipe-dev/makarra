import { Hono } from "hono";
import { errorBody } from "./http";
import { apiRoutes } from "./routes/api";
import { appLoginRoutes } from "./routes/app-login";
import { connectionRoutes } from "./routes/connections";
import { entitlementRoutes } from "./routes/entitlement";
import { oauthAuthorizeRoutes } from "./routes/oauth-authorize";
import { pageRoutes } from "./routes/pages";
import { siteRoutes } from "./routes/site";
import type { Clock } from "./routes/training-support";

export function createApp(clock: Clock = Date.now): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the onError contract; its Context is a mutable router type that no readonly mapping can express.
  app.onError((_error, c) => c.json(errorBody("internal", "Unexpected failure."), 500));

  app.route("/", siteRoutes());
  app.route("/", pageRoutes());
  app.route("/", appLoginRoutes());
  app.route("/", connectionRoutes());
  app.route("/", oauthAuthorizeRoutes());
  app.route("/", apiRoutes(clock));
  app.route("/", entitlementRoutes());

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.all("*", (c) =>
    c.json({ error: { code: "not_implemented", message: "Not implemented." } }, 501),
  );

  return app;
}
