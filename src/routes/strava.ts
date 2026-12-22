import { Hono } from "hono";
import { stravaConnectRoutes } from "./strava-connect";
import { stravaExportPageRoutes } from "./strava-export-page";
import { stravaExportSendRoutes } from "./strava-export-send";

/** The browser side of the Strava export: OAuth, the export entry, preview and send. */
export function stravaPageRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  app.route("/", stravaConnectRoutes());
  app.route("/", stravaExportPageRoutes());
  app.route("/", stravaExportSendRoutes());

  return app;
}
