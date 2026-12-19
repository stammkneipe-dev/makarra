import { Hono } from "hono";
import { findProgram, listPrograms } from "../db/programs";
import { fittingItems } from "../domain/workout-catalog";
import { validationError } from "../http";
import { availableQuerySchema } from "../program-schemas";
import { zodIssues } from "../schemas";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

/** GET /api/programs and /api/programs/:id with display_* in the request's language. */
export function programReadRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/programs", async (c) => {
    const query = availableQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    const programs = await listPrograms(c.env.DB, c.get("userId"), c.get("locale"));

    return c.json({ programs: fittingItems(programs, query.data.available) });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/programs/:id", async (c) => {
    const program = await findProgram(
      c.env.DB,
      c.req.param("id"),
      c.get("userId"),
      c.get("locale"),
    );

    return program === undefined ? c.json(notFound("program"), 404) : c.json(program);
  });

  return app;
}
