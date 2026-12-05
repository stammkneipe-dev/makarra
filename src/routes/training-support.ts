import { createMiddleware } from "hono/factory";
import { bearerAuth, RETRY_AFTER_SECONDS } from "../bearer";
import { findExercise } from "../db/exercises";
import { findSession } from "../db/sessions";
import type { Locale } from "../domain/locale";
import { requestLocale } from "../domain/locale";
import { setKindOf } from "../domain/set-kind";
import { errorBody, unauthorizedBody, unavailableBody } from "../http";
import { identityGate } from "../identity-gate";
import type { SetKind, ErrorBody, Exercise } from "../types";

export type { Locale } from "../domain/locale";

/** locale is the request's language for exercise_display_name (ADR-019), read once by requireUser. */
export type TrainingEnv = { Bindings: Env; Variables: { userId: string; locale: Locale } };

/** Milliseconds since the epoch; injected so "today" in Berlin is fixed under test. */
export type Clock = () => number;

/**
 * The bearer key's user, `ft_` or `stk_`. A Talos key the identity gate cannot vouch for right now
 * gets a 503 with Retry-After, never a 401, so no client throws a valid key away.
 */
export const requireUser = createMiddleware<TrainingEnv>(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  async (c, next) => {
    const auth = await bearerAuth(c.env.DB, identityGate(c.env), c.req.header("Authorization"));

    if (auth.kind === "unauthorized") return c.json(unauthorizedBody(), 401);

    if (auth.kind === "unavailable") {
      c.header("Retry-After", RETRY_AFTER_SECONDS);

      return c.json(unavailableBody(), 503);
    }

    c.set("userId", auth.userId);
    c.set("locale", requestLocale(c.req.query("locale"), c.req.header("Accept-Language")));
    c.header("Vary", "Accept-Language");

    return next();
  },
);

export type AttachRefusal = { readonly status: 404 | 409; readonly body: ErrorBody };

export type Attachable =
  | { readonly ok: true; readonly kind: SetKind }
  | { readonly ok: false; readonly refusal: AttachRefusal };

/** Only global or own strength and cardio exercises can be attached to a strength session or plan. */
export function attachable(
  exercise: Readonly<Exercise> | undefined,
  exerciseId: string,
): Attachable {
  const refusal = attachRefusal(exercise, exerciseId);

  if (refusal !== undefined) return { ok: false, refusal };

  const kind = exercise === undefined ? undefined : setKindOf(exercise);

  return { ok: true, kind: kind ?? "strength" };
}

export function attachRefusal(
  exercise: Readonly<Exercise> | undefined,
  exerciseId: string,
): AttachRefusal | undefined {
  if (exercise === undefined)
    return {
      status: 404,
      body: {
        error: { code: "not_found", message: "No such exercise.", details: { id: exerciseId } },
      },
    };

  if (exercise.kind === "bike")
    return {
      status: 409,
      body: {
        error: {
          code: "conflict",
          message: "A bike exercise cannot be attached to a strength session.",
          details: { id: exerciseId, reason: "exercise_kind" },
        },
      },
    };

  return undefined;
}

export type EntryKinds<E> =
  | { readonly ok: true; readonly entries: { readonly entry: E; readonly kind: SetKind }[] }
  | { readonly ok: false; readonly refusal: AttachRefusal };

/** Looks every exercise up once and pairs each entry with its kind, or names the first refusal. */
export async function entryKinds<E extends Readonly<{ exercise_id: string }>>(
  db: Readonly<D1Database>,
  entries: readonly E[],
  userId: string,
): Promise<EntryKinds<E>> {
  const ids = [...new Set(entries.map((entry) => entry.exercise_id))];
  const exercises = await Promise.all(ids.map((id) => findExercise(db, id, userId)));
  const kinds = new Map<string, SetKind>();

  for (const [index, id] of ids.entries()) {
    const result = attachable(exercises[index], id);

    if (!result.ok) return result;

    kinds.set(id, result.kind);
  }

  return {
    ok: true,
    entries: entries.map((entry) => ({ entry, kind: kinds.get(entry.exercise_id) ?? "strength" })),
  };
}

export type StrengthLookup =
  | { readonly found: true; readonly exercise: Exercise }
  | { readonly found: false; readonly status: 400 | 404; readonly body: ErrorBody };

/** Read models exist only for strength exercises; a bike exercise is a bad request, not a miss. */
export function strengthLookup(
  exercise: Readonly<Exercise> | undefined,
  exerciseId: string,
): StrengthLookup {
  if (exercise === undefined) return { found: false, status: 404, body: notFound("exercise") };

  if (exercise.kind !== "strength")
    return {
      found: false,
      status: 400,
      body: {
        error: {
          code: "validation",
          message: "Only a strength exercise has history, personal bests, and progression.",
          details: { id: exerciseId, reason: "exercise_kind" },
        },
      },
    };

  return { found: true, exercise: { ...exercise } };
}

export function notFound(what: string): ErrorBody {
  return errorBody("not_found", "No such " + what + ".");
}

/** A linked session must be the user's own strength session. */
export async function sessionRefusal(
  db: Readonly<D1Database>,
  sessionId: string,
  userId: string,
): Promise<string | undefined> {
  const session = await findSession(db, sessionId, userId);

  if (session === undefined) return "No such session.";

  return session.type === "strength" ? undefined : "A plan can only link a strength session.";
}
