import { Hono } from "hono";
import { z } from "zod";
import { loginIdentity, stateBoundToBrowser } from "../auth";
import { takeLoginTransaction } from "../db/users";
import { loginRedirect } from "../http";
import { resolveUserIdentity } from "../identity";
import type { OidcProviderConfig } from "../oidc";
import { findProvider, oidcVars } from "../oidc";
import { legacyLinkIssuer } from "../oidc-migration";
import { finishLogin } from "./login-finish";
import { askBeforeSignup } from "./signup";

const CallbackQuerySchema = z.object({ state: z.string().min(1), code: z.string().min(1) });

interface CallbackRequest {
  readonly url: string;
  readonly cookie: string | null;
}

/** Checks the callback against its one-time transaction and resolves the verified identity. */
async function completeCallback(
  db: Readonly<D1Database>,
  provider: OidcProviderConfig,
  legacyIssuer: string | undefined,
  request: CallbackRequest,
): Promise<Response> {
  const query = CallbackQuerySchema.safeParse(
    Object.fromEntries(new URL(request.url).searchParams),
  );

  if (!query.success) return loginRedirect("invalid_callback");

  const bound = await stateBoundToBrowser(request.cookie, query.data.state);

  if (!bound) return loginRedirect("state");

  const nowIso = new Date().toISOString();
  const transaction = await takeLoginTransaction(db, query.data.state, nowIso);

  if (transaction === undefined || transaction.providerId !== provider.id)
    return loginRedirect("expired");

  const identity = await loginIdentity(request.url, provider, query.data.state, transaction);

  if (identity === null) return loginRedirect("provider");

  const policy = { requireEmailVerified: provider.requireEmailVerified, legacyIssuer };
  const resolution = await resolveUserIdentity(db, identity, policy, nowIso);

  if (resolution.kind === "confirm_signup")
    return askBeforeSignup(db, identity, transaction.client, request.url);

  if (resolution.kind !== "user") return loginRedirect(resolution.kind);

  return finishLogin(db, resolution.userId, transaction.client, request);
}

export function callbackRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/auth/oidc/:provider/callback", (c) => {
    const vars = oidcVars(c.env);
    const provider = findProvider(vars, c.req.param("provider"));

    if (provider === undefined) return loginRedirect("invalid_callback");

    return completeCallback(c.env.DB, provider, legacyLinkIssuer(vars), {
      url: c.req.url,
      cookie: c.req.raw.headers.get("Cookie"),
    });
  });

  return app;
}
