import { Hono } from "hono";
import { loginRoutes } from "./login";
import { logoutRoutes } from "./logout";
import { importRoutes } from "./import";
import { callbackRoutes } from "./login-callback";
import { shareAcceptRoutes } from "./share-accept";
import { trainerRoutes } from "./trainer-pages";
import { signupRoutes } from "./signup";
import { tokenFormRoutes } from "./token-forms";
import { stravaPageRoutes } from "./strava";

export function pageRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  app.route("/", loginRoutes());
  app.route("/", logoutRoutes());
  app.route("/", callbackRoutes());
  app.route("/", signupRoutes());
  app.route("/", tokenFormRoutes());
  app.route("/", shareAcceptRoutes());
  app.route("/", importRoutes());
  app.route("/", stravaPageRoutes());
  app.route("/", trainerRoutes());

  return app;
}
