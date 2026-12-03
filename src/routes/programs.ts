import { Hono } from "hono";
import type { z } from "zod";
import type { ProgramFields } from "../db/programs";
import {
  deleteProgram,
  findProgram,
  findProgramByRequest,
  insertProgram,
  listPrograms,
  updateProgram,
} from "../db/programs";
import { errorBody, validationError } from "../http";
import { programCreateSchema, programPatchSchema } from "../program-schemas";
import type { Program } from "../program-types";
import { zodIssues } from "../schemas";
import type { ErrorBody } from "../types";
import type { Refusal } from "./program-support";
import { prepareProgram } from "./program-support";
import type { TrainingEnv } from "./training-support";
import { notFound } from "./training-support";

type ProgramCreate = z.infer<typeof programCreateSchema>;

export type CreatedProgram =
  | { readonly ok: true; readonly replay: boolean; readonly program: Program | undefined }
  | ({ readonly ok: false } & Refusal);

const BUILTIN: ErrorBody = {
  error: {
    code: "conflict",
    message: "A built-in program cannot be changed.",
    details: { reason: "builtin" },
  },
};

/** POST /api/programs and create_program: replay, checks, insert. */
export async function createProgram(
  db: Readonly<D1Database>,
  body: Readonly<ProgramCreate>,
  userId: string,
): Promise<CreatedProgram> {
  const requestId = body.client_request_id;

  const replay =
    requestId === undefined ? undefined : await findProgramByRequest(db, requestId, userId);

  if (replay !== undefined) return { ok: true, replay: true, program: replay };

  const prepared = await prepareProgram(db, body.workouts, userId);

  if (!prepared.ok) return prepared;

  const id = crypto.randomUUID();

  await insertProgram(db, {
    id,
    userId,
    clientRequestId: requestId ?? null,
    title: body.title,
    description: body.description ?? null,
    experience: body.experience ?? "beginner",
    equipment: body.equipment ?? "gym",
    sessions_per_week: body.sessions_per_week,
    weeks: body.weeks,
    deload_week: body.deload_week ?? null,
    deload_load_percent: body.deload_load_percent ?? 70,
    workouts: prepared.workouts,
    nowIso: new Date().toISOString(),
  });

  return { ok: true, replay: false, program: await findProgram(db, id, userId) };
}

export function programRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/programs", async (c) =>
    c.json({ programs: await listPrograms(c.env.DB, c.get("userId")) }),
  );

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/programs", async (c) => {
    const body = programCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid program.", zodIssues(body.error.issues)), 400);

    const created = await createProgram(c.env.DB, body.data, c.get("userId"));

    if (!created.ok) return c.json(created.body, created.status);

    if (created.replay) c.header("X-Idempotent-Replay", "true");

    return c.json(created.program, created.replay ? 200 : 201);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/programs/:id", async (c) => {
    const program = await findProgram(c.env.DB, c.req.param("id"), c.get("userId"));

    return program === undefined ? c.json(notFound("program"), 404) : c.json(program);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/programs/:id", async (c) => {
    const userId = c.get("userId");
    const program = await findProgram(c.env.DB, c.req.param("id"), userId);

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
    const program = await findProgram(c.env.DB, c.req.param("id"), userId);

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
      workouts === undefined ? undefined : await prepareProgram(c.env.DB, workouts, userId);

    if (prepared !== undefined && !prepared.ok) return c.json(prepared.body, prepared.status);

    await updateProgram(c.env.DB, program.id, fields, prepared?.workouts, new Date().toISOString());

    return c.json(await findProgram(c.env.DB, program.id, userId));
  });

  return app;
}
