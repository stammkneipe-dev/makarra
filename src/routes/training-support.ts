import { createMiddleware } from "hono/factory";
import { bearerUser } from "../auth";
import { errorBody, unauthorizedBody } from "../http";
import type { ErrorBody, Exercise } from "../types";

export type TrainingEnv = { Bindings: Env; Variables: { userId: string } };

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

export function notFound(what: string): ErrorBody {
  return errorBody("not_found", "No such " + what + ".");
}
