import { findLimitedJoints } from "../db/account";
import { findExercise } from "../db/exercises";
import { findSession } from "../db/sessions";
import { isExcludedFor } from "../domain/joint-loads";
import type { Locale } from "../domain/locale";
import { setKindOf } from "../domain/set-kind";
import { errorBody, validationError } from "../http";
import type { LimitedJoint } from "../joint-types";
import type { SetKind, ErrorBody, Exercise } from "../types";

export type { Locale } from "../domain/locale";

/** Milliseconds since the epoch; injected so "today" in Berlin is fixed under test. */
export type Clock = () => number;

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
  locale: Locale,
): Promise<string | undefined> {
  const session = await findSession(db, sessionId, userId, locale);

  if (session === undefined) return "No such session.";

  return session.type === "strength" ? undefined : "A plan can only link a strength session.";
}

/** The marked joints of a profile; none when the user has no profile row (issue #438). */
export function limitationsFor(
  db: Readonly<D1Database>,
  userId: string,
): Promise<readonly LimitedJoint[]> {
  return findLimitedJoints(db, userId);
}

/**
 * Drops exercises that heavily load a marked joint. An exercise without a reviewed load stays:
 * the filter never guesses a load for the whole catalog (issue #438).
 */
export function keepForLimitations<T extends Readonly<{ exercise_id: string }>>(
  exercises: readonly T[],
  limited: readonly LimitedJoint[],
): T[] {
  return exercises.filter((exercise) => !isExcludedFor(limited, exercise.exercise_id));
}

/** The 400 for a session_id that is not the user's strength session, or undefined when fine. */
export async function refusedSession(
  db: Readonly<D1Database>,
  sessionId: string | null,
  planSessionId: string | null,
  userId: string,
  locale: Locale,
): Promise<ErrorBody | undefined> {
  if (sessionId === null || sessionId === planSessionId) return undefined;

  const refused = await sessionRefusal(db, sessionId, userId, locale);

  return refused === undefined
    ? undefined
    : validationError(refused, [{ path: "session_id", message: refused }]);
}
