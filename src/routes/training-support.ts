import { createMiddleware } from "hono/factory";
import { bearerUser } from "../auth";
import { errorBody, unauthorizedBody } from "../http";
import type { ErrorBody, Exercise } from "../types";

export type TrainingEnv = { Bindings: Env; Variables: { userId: string } };

/** Milliseconds since the epoch; injected so "today" in Berlin is fixed under test. */
export type Clock = () => number;

export const requireUser = createMiddleware<TrainingEnv>(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  async (c, next) => {
    const user = await bearerUser(c.env.DB, c.req.header("Authorization"));

    if (user === undefined) return c.json(unauthorizedBody(), 401);

    c.set("userId", user.userId);

    return next();
  },
);

export type AttachRefusal = { readonly status: 404 | 409; readonly body: ErrorBody };

/** Only global or own strength exercises can be attached to a strength session. */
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

  if (exercise.kind !== "strength")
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
