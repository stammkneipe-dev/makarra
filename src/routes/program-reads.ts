import { Hono } from "hono";
import { findProgram, listPrograms } from "../db/programs";
import type { Locale } from "../domain/locale";
import { requestLocale } from "../domain/locale";
import { programReadQuerySchema } from "../program-schemas";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

/** ?locale= wins over Accept-Language (ADR-019); an unknown value falls back like a missing one. */
function readLocale(query: Readonly<Record<string, string>>, header: string | undefined): Locale {
  const parsed = programReadQuerySchema.safeParse(query);

  return requestLocale(parsed.data?.locale, header);
}

/** GET /api/programs and /api/programs/:id with display_* in the request's language. */
export function programReadRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/programs", async (c) => {
    const locale = readLocale(c.req.query(), c.req.header("Accept-Language"));

    c.header("Vary", "Accept-Language");

    return c.json({ programs: await listPrograms(c.env.DB, c.get("userId"), locale) });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/programs/:id", async (c) => {
    const locale = readLocale(c.req.query(), c.req.header("Accept-Language"));
    const program = await findProgram(c.env.DB, c.req.param("id"), c.get("userId"), locale);

    c.header("Vary", "Accept-Language");

    return program === undefined ? c.json(notFound("program"), 404) : c.json(program);
  });

  return app;
}
