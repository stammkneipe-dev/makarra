import { Hono } from "hono";
import type { z } from "zod";
import { findExercise } from "../db/exercises";
import type { NewSession, SessionMetadata } from "../db/sessions";
import {
  deleteSession,
  findSession,
  findSessionByRequest,
  insertSession,
  listSessions,
  updateSession,
} from "../db/sessions";
import { validationError } from "../http";
import {
  sessionCreateSchema,
  sessionListQuerySchema,
  sessionPatchSchema,
  zodIssues,
} from "../schemas";
import type { BikeSession, StrengthSession } from "../types";
import type { AttachRefusal, TrainingEnv } from "./training-support";
import { attachRefusal, notFound } from "./training-support";

type SessionCreate = z.infer<typeof sessionCreateSchema>;

export function sessionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", sessionCollectionRoutes());
  app.route("/", sessionItemRoutes());
  app.route("/", sessionPatchRoutes());

  return app;
}

function newSession(body: Readonly<SessionCreate>, userId: string): NewSession {
  const base = {
    id: crypto.randomUUID(),
    userId,
    clientRequestId: body.client_request_id ?? null,
    performedOn: body.performed_on,
    notes: body.notes ?? null,
    nowIso: new Date().toISOString(),
  };

  if (body.type === "strength") return { ...base, type: "strength", exercises: body.exercises };

  return {
    ...base,
    type: "bike",
    durationMin: body.duration_min,
    distanceKm: body.distance_km ?? null,
    kcal: body.kcal ?? null,
  };
}

/** The first exercise in the body that cannot be attached, if any. */
async function exercisesRefusal(
  db: Readonly<D1Database>,
  body: Readonly<SessionCreate>,
  userId: string,
): Promise<AttachRefusal | undefined> {
  if (body.type === "bike") return undefined;

  const ids = [...new Set(body.exercises.map((entry) => entry.exercise_id))];
  const exercises = await Promise.all(ids.map((id) => findExercise(db, id, userId)));

  for (const [index, id] of ids.entries()) {
    const refusal = attachRefusal(exercises[index], id);

    if (refusal !== undefined) return refusal;
  }

  return undefined;
}

function metadataOf(
  session: Readonly<Omit<StrengthSession, "exercises">> | Readonly<BikeSession>,
): SessionMetadata {
  const bike = session.type === "bike";

  return {
    id: session.id,
    performed_on: session.performed_on,
    notes: session.notes,
    duration_min: bike ? session.duration_min : null,
    distance_km: bike ? session.distance_km : null,
    kcal: bike ? session.kcal : null,
  };
}

function sessionCollectionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/sessions", async (c) => {
    const query = sessionListQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    return c.json({ sessions: await listSessions(c.env.DB, c.get("userId"), query.data) });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/sessions", async (c) => {
    const userId = c.get("userId");
    const body = sessionCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid session.", zodIssues(body.error.issues)), 400);

    const requestId = body.data.client_request_id;

    const replay =
      requestId === undefined ? undefined : await findSessionByRequest(c.env.DB, requestId, userId);

    if (replay !== undefined) {
      c.header("X-Idempotent-Replay", "true");

      return c.json(replay, 200);
    }

    const refusal = await exercisesRefusal(c.env.DB, body.data, userId);

    if (refusal !== undefined) return c.json(refusal.body, refusal.status);

    const session = newSession(body.data, userId);

    await insertSession(c.env.DB, session);

    return c.json(await findSession(c.env.DB, session.id, userId), 201);
  });

  return app;
}

function sessionItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/sessions/:id", async (c) => {
    const session = await findSession(c.env.DB, c.req.param("id"), c.get("userId"));

    return session === undefined ? c.json(notFound("session"), 404) : c.json(session);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/sessions/:id", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");

    if ((await findSession(c.env.DB, id, userId)) === undefined)
      return c.json(notFound("session"), 404);

    await deleteSession(c.env.DB, id, userId);

    return c.json({ deleted: true, id });
  });

  return app;
}

function sessionPatchRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.patch("/api/sessions/:id", async (c) => {
    const userId = c.get("userId");
    const session = await findSession(c.env.DB, c.req.param("id"), userId);

    if (session === undefined) return c.json(notFound("session"), 404);

    const body = sessionPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid session patch.", zodIssues(body.error.issues)), 400);

    const { duration_min, distance_km, kcal } = body.data;

    if (
      session.type === "strength" &&
      (duration_min !== undefined || distance_km !== undefined || kcal !== undefined)
    )
      return c.json(
        validationError("A strength session has no bike fields.", [
          { path: "duration_min", message: "Not allowed on a strength session." },
        ]),
        400,
      );

    await updateSession(c.env.DB, metadataOf(session), userId, body.data, new Date().toISOString());

    return c.json(await findSession(c.env.DB, session.id, userId));
  });

  return app;
}
