import { Hono } from "hono";
import { errorBody, unavailableBody, validationError } from "../http";
import { identityGate } from "../identity-gate";
import { SHARE_RESOURCES } from "../keto";
import { zodIssues } from "../schemas";
import {
  invitationCreateSchema,
  shareCodeSchema,
  shareResourceQuerySchema,
  userIdParamSchema,
} from "../share-schemas";
import {
  acceptInvitation,
  createInvitation,
  endShare,
  invitationState,
  listShares,
} from "../shares";
import { sharedReadRoutes } from "./shared-reads";
import type { Clock, TrainingEnv } from "./training-support";
import { requireUser } from "./training-support";

const INVITATION_GONE = errorBody("not_found", "No such invitation, or it was used or expired.");

/** Invite links, the share lists, revoking, leaving, and the shared read-only views (#81). */
export function shareRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.use("/api/shares/*", requireUser);
  app.route("/", invitationRoutes());
  app.route("/", acceptRoutes());
  app.route("/", shareListRoutes());
  app.route("/", sharedReadRoutes(clock));

  return app;
}

function invitationRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/shares/invitations", async (c) => {
    const body = invitationCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid invitation.", zodIssues(body.error.issues)), 400);

    const origin = new URL(c.req.url).origin;

    const invitation = await createInvitation(
      c.env.DB,
      c.get("userId"),
      body.data.resources,
      origin,
    );

    c.header("Cache-Control", "no-store");

    return c.json(invitation, 201);
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/shares/invitations/:code", async (c) => {
    const code = shareCodeSchema.safeParse(c.req.param("code"));

    if (!code.success) return c.json(INVITATION_GONE, 404);

    const state = await invitationState(c.env.DB, code.data);

    return state.kind === "gone" ? c.json(INVITATION_GONE, 404) : c.json(state.preview);
  });

  return app;
}

function acceptRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/api/shares/invitations/:code/accept", async (c) => {
    const code = shareCodeSchema.safeParse(c.req.param("code"));

    if (!code.success) return c.json(INVITATION_GONE, 404);

    const gate = identityGate(c.env);
    const outcome = await acceptInvitation(c.env.DB, gate, code.data, c.get("userId"));

    if (outcome.kind === "gone") return c.json(INVITATION_GONE, 404);

    if (outcome.kind === "unavailable") return c.json(unavailableBody(), 503);

    return c.json(outcome.preview);
  });

  return app;
}

function shareListRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/api/shares", async (c) => {
    const shares = await listShares(c.env.DB, identityGate(c.env), c.get("userId"));

    return shares.kind === "ok" ? c.json(shares.value) : c.json(unavailableBody(), 503);
  });

  // The owner revokes a viewer; the viewer leaves an owner. Both delete the same tuples.
  for (const direction of ["outgoing", "incoming"] as const)
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
    app.delete(`/api/shares/${direction}/:userId`, async (c) => {
      const other = userIdParamSchema.safeParse(c.req.param("userId"));
      const query = shareResourceQuerySchema.safeParse(c.req.query());

      if (!other.success || !query.success)
        return c.json(
          validationError("Invalid share.", [{ path: "resource", message: "Unknown area." }]),
          400,
        );

      const self = c.get("userId");
      const resources = query.data.resource === undefined ? SHARE_RESOURCES : [query.data.resource];
      const outgoing = direction === "outgoing";
      const ownerId = outgoing ? self : other.data;
      const viewerId = outgoing ? other.data : self;

      const ended = await endShare(identityGate(c.env), ownerId, viewerId, resources);

      if (ended.kind === "unavailable") return c.json(unavailableBody(), 503);

      return c.json({ deleted: true, id: other.data });
    });

  return app;
}
