import { Hono } from "hono";
import type { z } from "zod";
import type { ProgramFields } from "../db/programs";
import { deleteProgram, findProgram, updateProgram } from "../db/programs";
import { errorBody, validationError } from "../http";
import { programCreateSchema, programPatchSchema } from "../program-schemas";
import { zodIssues } from "../schemas";
import type { ErrorBody } from "../types";
import { prepareProgram } from "../services/program-support";
import { createProgram } from "../services/programs";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

const BUILTIN: ErrorBody = {
  error: {
    code: "conflict",
    message: "A built-in program cannot be changed.",
    details: { reason: "builtin" },
  },
};

export function programRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/programs", async (c) => {
    const body = programCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid program.", zodIssues(body.error.issues)), 400);

    const created = await createProgram(c.env.DB, body.data, c.get("userId"), c.get("locale"));

    if (!created.ok) return c.json(created.body, created.status);

    if (created.replay) c.header("X-Idempotent-Replay", "true");

    return c.json(created.program, created.replay ? 200 : 201);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/programs/:id", async (c) => {
    const userId = c.get("userId");
    const program = await findProgram(c.env.DB, c.req.param("id"), userId, c.get("locale"));

    if (program === undefined) return c.json(notFound("program"), 404);

    if (program.builtin) return c.json(BUILTIN, 409);

    await deleteProgram(c.env.DB, program.id, userId);

    return c.json({ deleted: true, id: program.id });
  });

  app.route("/", programPatchRoutes());

  return app;
}

function patchedFields(
  program: Readonly<ProgramFields>,
  patch: Readonly<z.infer<typeof programPatchSchema>>,
): ProgramFields {
  return {
    title: patch.title ?? program.title,
    description: patch.description === undefined ? program.description : patch.description,
    experience: patch.experience ?? program.experience,
    equipment: patch.equipment ?? program.equipment,
    sessions_per_week: patch.sessions_per_week ?? program.sessions_per_week,
    weeks: patch.weeks ?? program.weeks,
    deload_week: patch.deload_week === undefined ? program.deload_week : patch.deload_week,
    deload_load_percent: patch.deload_load_percent ?? program.deload_load_percent,
  };
}

function programPatchRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/programs/:id", async (c) => {
    const userId = c.get("userId");
    const program = await findProgram(c.env.DB, c.req.param("id"), userId, c.get("locale"));

    if (program === undefined) return c.json(notFound("program"), 404);

    if (program.builtin) return c.json(BUILTIN, 409);

    const body = programPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid program patch.", zodIssues(body.error.issues)), 400);

    const fields = patchedFields(program, body.data);

    if (fields.deload_week !== null && fields.deload_week > fields.weeks)
      return c.json(errorBody("validation", "deload_week must be within weeks."), 400);

    const workouts = body.data.workouts;

    const prepared =
      workouts === undefined
        ? undefined
        : await prepareProgram(c.env.DB, workouts, userId, c.get("locale"));

    if (prepared !== undefined && !prepared.ok) return c.json(prepared.body, prepared.status);

    await updateProgram(c.env.DB, program.id, fields, prepared?.workouts, new Date().toISOString());

    return c.json(await findProgram(c.env.DB, program.id, userId, c.get("locale")));
  });

  return app;
}
