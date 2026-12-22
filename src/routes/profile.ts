import { Hono } from "hono";
import { findProfile, updateProfile } from "../db/account";
import { validationError } from "../http";
import { profilePatchSchema, zodIssues } from "../schemas";
import { gymRoutes } from "./gyms";
import { stravaApiRoutes } from "./strava-api";
import type { Clock, TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

export function profileRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // Gym profiles belong to the user's settings; mounted here keeps user-api one route group.
  app.route("/", gymRoutes());

  // The Strava connection is a setting of the user's account, so its routes live here too.
  app.route("/", stravaApiRoutes(clock));

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/profile", async (c) => {
    const userId = c.get("userId");
    const profile = await findProfile(c.env.DB, userId);

    // The id is additive: older apps ignore it, and a Worker that predates it simply omits it.
    return profile === undefined
      ? c.json(notFound("profile"), 404)
      : c.json({ id: userId, ...profile });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/profile", async (c) => {
    const userId = c.get("userId");
    const profile = await findProfile(c.env.DB, userId);

    if (profile === undefined) return c.json(notFound("profile"), 404);

    const body = profilePatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid profile patch.", zodIssues(body.error.issues)), 400);

    await updateProfile(c.env.DB, profile, userId, body.data, new Date().toISOString());
    const updated = await findProfile(c.env.DB, userId);

    return updated === undefined
      ? c.json(notFound("profile"), 404)
      : c.json({ id: userId, ...updated });
  });

  return app;
}
