import { Hono } from "hono";
import { sessionUser } from "../auth";
import { errorBody, unauthorizedBody } from "../http";
import { templatePages } from "./trainer-templates";
import { trainerViews } from "./trainer-views";
import { coachForms } from "./coach-plan-forms";
import { enduranceTrainerWebRoutes } from "./endurance-trainer";
import { requestRoutes, ROOT } from "./trainer";
import { type TrainingEnv, localeMiddleware } from "./training-support";

export function trainerRoutes() {
  const app = new Hono<TrainingEnv>();

  for (const path of ["/trainer/*", ROOT + "/*", "/share/request"]) {
    app.use(path, localeMiddleware);
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
    app.use(path, async (c, next) => {
      const session = await sessionUser(c.env.DB, c.req.header("Cookie") ?? null);

      if (session === undefined)
        return c.req.path.startsWith("/api/")
          ? c.json(unauthorizedBody(), 401)
          : c.redirect("/login");

      if (
        c.req.method !== "GET" &&
        c.req.method !== "HEAD" &&
        c.req.header("Origin") !== new URL(c.req.url).origin
      )
        return c.json(errorBody("forbidden", "Invalid origin."), 403);
      c.set("userId", session.userId);
      await next();
      c.header("Cache-Control", "no-store");
      c.header("Content-Security-Policy", "frame-ancestors 'none'");

      return c.res;
    });
  }

  app.route("/", requestRoutes());
  app.route("/", templatePages());
  app.route("/", trainerViews());
  app.route("/", coachForms());
  app.route("/", enduranceTrainerWebRoutes());

  return app;
}
