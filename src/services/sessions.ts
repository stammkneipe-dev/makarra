import type { z } from "zod";
import { findPlan, updatePlan } from "../db/plans";
import type { NewSession, NewSessionBase } from "../db/sessions";
import { findSession, findSessionByRequest, insertSession } from "../db/sessions";
import { checkEntries, loggedSet } from "../domain/set-kind";
import { validationError } from "../http";
import type { sessionCreateSchema } from "../schemas";
import type { ErrorBody, Session } from "../types";
import { afterProgramPlan } from "./program-runs";
import type { Clock, Locale } from "./training";
import { entryKinds, notFound } from "./training";

type SessionCreate = z.infer<typeof sessionCreateSchema>;

/** A create the API refuses, with the HTTP status and body REST answers. */
export type SessionRefusal = {
  readonly ok: false;
  readonly status: 400 | 404 | 409;
  readonly body: ErrorBody;
};

export type PreparedSession = { readonly ok: true; readonly session: NewSession } | SessionRefusal;

/** The plan a logged session completes, and the clock the program run reads "today" from. */
export interface PlanCompletion {
  readonly planId: string;
  readonly clock: Clock;
}

export type LoggedSession =
  | { readonly ok: true; readonly replay: boolean; readonly session: Session }
  | SessionRefusal;

function sessionBase(body: Readonly<SessionCreate>, userId: string): NewSessionBase {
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
export async function prepareSession(
  db: Readonly<D1Database>,
  body: Readonly<SessionCreate>,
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

/** The plan fields completing it reads and writes. */
type CompletablePlan = Readonly<{
  id: string;
  planned_on: string;
  title: string;
  notes: string | null;
  program_run_id: string | null;
}>;

type PlanLookup = {
  readonly plan: CompletablePlan | undefined;
  readonly refusal: SessionRefusal | undefined;
};

/** The plan to complete, or the refusal REST answers for a plan that is not the user's. */
async function planFor(
  db: Readonly<D1Database>,
  planCompletion: Readonly<PlanCompletion> | undefined,
  userId: string,
  locale: Locale,
): Promise<PlanLookup> {
  if (planCompletion === undefined) return { plan: undefined, refusal: undefined };

  const plan = await findPlan(db, planCompletion.planId, userId, locale);

  return plan === undefined
    ? { plan: undefined, refusal: { ok: false, status: 404, body: notFound("plan") } }
    : { plan, refusal: undefined };
}

/** What the app's PATCH /api/plans/:id does after a workout: done, linked, run counted once. */
async function completePlan(
  db: Readonly<D1Database>,
  plan: CompletablePlan,
  sessionId: string,
  nowIso: string,
  userId: string,
  clock: Clock,
  locale: Locale,
): Promise<void> {
  await updatePlan(
    db,
    plan.id,
    userId,
    {
      planned_on: plan.planned_on,
      title: plan.title,
      notes: plan.notes,
      status: "done",
      session_id: sessionId,
    },
    nowIso,
  );

  await afterProgramPlan(
    db,
    plan,
    { status: "done", sessionId, swapped: [] },
    userId,
    clock,
    locale,
  );
}

async function readBack(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  locale: Locale,
): Promise<Session> {
  const session = await findSession(db, id, userId, locale);

  if (session === undefined) throw new Error("The logged session could not be read back.");

  return session;
}

/**
 * POST /api/sessions and the MCP log_swim and log_strength_session tools: replay by
 * client_request_id, the same checks, the insert, and the read model. With a plan the session
 * completes it after the insert, as the app does, so the program run counts it once.
 */
export async function logSession(
  db: Readonly<D1Database>,
  body: Readonly<SessionCreate>,
  userId: string,
  locale: Locale,
  planCompletion?: Readonly<PlanCompletion>,
): Promise<LoggedSession> {
  const requestId = body.client_request_id;

  const replay =
    requestId === undefined ? undefined : await findSessionByRequest(db, requestId, userId, locale);

  if (replay !== undefined) return { ok: true, replay: true, session: replay };

  const prepared = await prepareSession(db, body, userId);

  if (!prepared.ok) return prepared;

  const completion = await planFor(db, planCompletion, userId, locale);

  if (completion.refusal !== undefined) return completion.refusal;

  await insertSession(db, prepared.session);

  if (completion.plan !== undefined && planCompletion !== undefined)
    await completePlan(
      db,
      completion.plan,
      prepared.session.id,
      prepared.session.nowIso,
      userId,
      planCompletion.clock,
      locale,
    );

  return {
    ok: true,
    replay: false,
    session: await readBack(db, prepared.session.id, userId, locale),
  };
}
