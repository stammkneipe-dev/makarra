import { createMiddleware } from "hono/factory";
import { bearerAuth, RETRY_AFTER_SECONDS } from "../bearer";
import type { Locale } from "../domain/locale";
import { requestLocale } from "../domain/locale";
import { unauthorizedBody, unavailableBody } from "../http";
import { identityGate } from "../identity-gate";

export type { Locale } from "../domain/locale";

export type { AttachRefusal, Attachable, Clock } from "../services/training";

export {
  attachable,
  entryKinds,
  keepForLimitations,
  limitationsFor,
  notFound,
  sessionRefusal,
  strengthLookup,
} from "../services/training";

/** locale is the request's language for exercise_display_name (ADR-019), read once by requireUser. */
export type TrainingEnv = { Bindings: Env; Variables: { userId: string; locale: Locale } };

export const localeMiddleware = createMiddleware<TrainingEnv>(
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  (c, next) => {
    c.set("locale", requestLocale(c.req.query("locale"), c.req.header("Accept-Language")));
    c.header("Vary", "Accept-Language");

    return next();
  },
);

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

    return localeMiddleware(c, next);
  },
);
