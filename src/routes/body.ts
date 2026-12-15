import { Hono } from "hono";
import { bodyweightRoutes } from "./bodyweight";
import { measurementRoutes } from "./measurements";
import { photoRoutes } from "./photos";
import type { Clock, TrainingEnv } from "./training-support";

/** Everything about the body: bodyweight, measurements, and progress photos (#287). */
export function bodyRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", bodyweightRoutes(clock));
  app.route("/", measurementRoutes(clock));
  app.route("/", photoRoutes());

  return app;
}
