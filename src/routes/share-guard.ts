import { createMiddleware } from "hono/factory";
import { unavailableBody } from "../http";
import type { Locale } from "../domain/locale";
import { identityGate } from "../identity-gate";
import { userIdParamSchema } from "../share-schemas";
import type { ShareResource } from "../share-types";
import { ownerAccess } from "../shares";
import { notFound } from "./training-support";

/** A route under /api/users/:ownerId: the bearer's user and the owner whose data it reads. */
export type SharedEnv = {
  Bindings: Env;
  Variables: { userId: string; ownerId: string; locale: Locale };
};

/**
 * Lets the request through when the bearer's user may read the owner's area: their own, or shared
 * through Keto. Without a share the answer is the same 404 as for any other user's data; Keto
 * unreachable is a 503, and the user's own data never waits for Keto.
 */
export function requireShare(resource: ShareResource) {
  return createMiddleware<SharedEnv>(
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
    async (c, next) => {
      const owner = userIdParamSchema.safeParse(c.req.param("ownerId"));

      if (!owner.success) return c.json(notFound("user"), 404);

      const access = await ownerAccess(identityGate(c.env), c.get("userId"), owner.data, resource);

      if (access === "unavailable") return c.json(unavailableBody(), 503);

      if (access === "denied") return c.json(notFound("user"), 404);

      c.set("ownerId", owner.data);

      return next();
    },
  );
}
