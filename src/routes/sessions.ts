import { Hono } from "hono";
import type { z } from "zod";
import type { NewSession, NewSessionBase, SessionMetadata } from "../db/sessions";
import {
  deleteSession,
  findSession,
  findSessionByRequest,
  insertSession,
  listSessions,
  updateSession,
} from "../db/sessions";
import { checkEntries, loggedSet } from "../domain/set-kind";
import { validationError } from "../http";
import {
  sessionCreateSchema,
  sessionListQuerySchema,
  sessionPatchSchema,
  zodIssues,
} from "../schemas";
import type { BikeSession, ErrorBody, StrengthSession, SwimSession } from "../types";
import { checkedOrder } from "./session-order";
import type { TrainingEnv } from "./training-support";
import { entryKinds, notFound } from "./training-support";

type SessionCreate = z.infer<typeof sessionCreateSchema>;

type SessionPatch = z.infer<typeof sessionPatchSchema>;

export function sessionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.route("/", sessionCollectionRoutes());
  app.route("/", sessionItemRoutes());
  app.route("/", sessionPatchRoutes());

  return app;
}

type SessionBody = Readonly<SessionCreate>;

type PreparedSession = { readonly ok: true; readonly session: NewSession } | Refused;

type Refused = { readonly ok: false; readonly status: 400 | 404 | 409; readonly body: ErrorBody };

function sessionBase(body: SessionBody, userId: string): NewSessionBase {
  return {
    id: crypto.randomUUID(),
    userId,
    clientRequestId: body.client_request_id ?? null,
    performedOn: body.performed_on,
    notes: body.notes ?? null,
    nowIso: new Date().toISOString(),
  };
}

/** Bike and swim take their own fields; a strength session checks its exercises and sets. */
async function prepareSession(
  db: Readonly<D1Database>,
  body: SessionBody,
  userId: string,
): Promise<PreparedSession> {
  const base = sessionBase(body, userId);

  if (body.type === "bike")
    return {
      ok: true,
      session: {
        ...base,
        type: "bike",
        durationMin: body.duration_min,
        distanceKm: body.distance_km ?? null,
        kcal: body.kcal ?? null,
      },
    };

  if (body.type === "swim")
    return {
      ok: true,
      session: {
        ...base,
        type: "swim",
        durationMin: body.duration_min,
        distanceM: body.distance_m ?? null,
        poolLengthM: body.pool_length_m ?? null,
        kcal: body.kcal ?? null,
      },
    };

  const kinds = await entryKinds(db, body.exercises, userId);

  if (!kinds.ok) return { ok: false, ...kinds.refusal };

  const checked = checkEntries(kinds.entries, loggedSet);

  if (!checked.ok)
    return { ok: false, status: 400, body: validationError("Invalid session.", [checked.issue]) };

  return { ok: true, session: { ...base, type: "strength", exercises: checked.value } };
}

function metadataOf(
  session:
    | Readonly<Omit<StrengthSession, "exercises">>
    | Readonly<BikeSession>
    | Readonly<SwimSession>,
): SessionMetadata {
  const common = {
    id: session.id,
    performed_on: session.performed_on,
    notes: session.notes,
    duration_min: null,
    distance_km: null,
    distance_m: null,
    pool_length_m: null,
    kcal: null,
  };

  if (session.type === "bike")
    return {
      ...common,
      duration_min: session.duration_min,
      distance_km: session.distance_km,
      kcal: session.kcal,
    };

  if (session.type === "swim")
    return {
      ...common,
      duration_min: session.duration_min,
      distance_m: session.distance_m,
      pool_length_m: session.pool_length_m,
      kcal: session.kcal,
    };

  return common;
}

/** The first patch field the session's type does not have, or null; type cannot change. */
function foreignField(type: SessionCreate["type"], patch: Readonly<SessionPatch>): string | null {
  const fields = {
    duration_min: patch.duration_min,
    distance_km: patch.distance_km,
    distance_m: patch.distance_m,
    pool_length_m: patch.pool_length_m,
    kcal: patch.kcal,
  };

  const allowed: readonly string[] = {
    strength: [],
    bike: ["duration_min", "distance_km", "kcal"],
    swim: ["duration_min", "distance_m", "pool_length_m", "kcal"],
  }[type];

  for (const [name, value] of Object.entries(fields))
    if (value !== undefined && !allowed.includes(name)) return name;

  return null;
}

function sessionCollectionRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/sessions", async (c) => {
    const query = sessionListQuerySchema.safeParse(c.req.query());

    if (!query.success)
      return c.json(validationError("Invalid query.", zodIssues(query.error.issues)), 400);

    return c.json({
      sessions: await listSessions(c.env.DB, c.get("userId"), query.data, c.get("locale")),
    });
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/sessions", async (c) => {
    const userId = c.get("userId");
    const body = sessionCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid session.", zodIssues(body.error.issues)), 400);

    const requestId = body.data.client_request_id;

    const replay =
      requestId === undefined
        ? undefined
        : await findSessionByRequest(c.env.DB, requestId, userId, c.get("locale"));

    if (replay !== undefined) {
      c.header("X-Idempotent-Replay", "true");

      return c.json(replay, 200);
    }

    const prepared = await prepareSession(c.env.DB, body.data, userId);

    if (!prepared.ok) return c.json(prepared.body, prepared.status);

    await insertSession(c.env.DB, prepared.session);

    return c.json(await findSession(c.env.DB, prepared.session.id, userId, c.get("locale")), 201);
  });

  return app;
}

function sessionItemRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/sessions/:id", async (c) => {
    const session = await findSession(
      c.env.DB,
      c.req.param("id"),
      c.get("userId"),
      c.get("locale"),
    );

    return session === undefined ? c.json(notFound("session"), 404) : c.json(session);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.delete("/api/sessions/:id", async (c) => {
    const userId = c.get("userId");
    const id = c.req.param("id");

    if ((await findSession(c.env.DB, id, userId, c.get("locale"))) === undefined)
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
    const session = await findSession(c.env.DB, c.req.param("id"), userId, c.get("locale"));

    if (session === undefined) return c.json(notFound("session"), 404);

    const body = sessionPatchSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid session patch.", zodIssues(body.error.issues)), 400);

    const foreign = foreignField(session.type, body.data);

    if (foreign !== null)
      return c.json(
        validationError("A " + session.type + " session has no " + foreign + ".", [
          { path: foreign, message: "Not allowed on a " + session.type + " session." },
        ]),
        400,
      );

    const stored = session.type === "strength" ? session.exercises : undefined;
    const order = await checkedOrder(c.env.DB, stored, body.data.exercise_order, userId);

    if (!order.ok) return c.json(order.body, 400);

    const nowIso = new Date().toISOString();

    await updateSession(c.env.DB, metadataOf(session), userId, body.data, nowIso, order.entries);

    return c.json(await findSession(c.env.DB, session.id, userId, c.get("locale")));
  });

  return app;
}
