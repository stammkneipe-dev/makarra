import { Hono } from "hono";
import { userApiTokens } from "../api-keys";
import { sessionUser } from "../auth";
import type { GrantView } from "../dashboard/dashboard";
import { dashboardPage } from "../dashboard/dashboard";
import { errorBody } from "../http";
import { identityGate } from "../identity-gate";
import { oauthHelpers } from "../oauth";
import { exportPageRoutes } from "./export-page";
import { DASHBOARD_PATH } from "./login-finish";

/** The user's OAuth grants with the client name each was registered under. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the library reads OAUTH_KV from the runtime's mutable Env type.
async function grantViews(env: Env, userId: string): Promise<GrantView[]> {
  const helpers = oauthHelpers(env);
  const { items } = await helpers.listUserGrants(userId);
  const views: GrantView[] = [];

  for (const grant of items) {
    // oxlint-disable-next-line no-await-in-loop -- a user has a handful of grants; one lookup each keeps the order.
    const client = await helpers.lookupClient(grant.clientId);

    views.push({
      id: grant.id,
      clientName: client?.clientName ?? grant.clientId,
      createdOn: new Date(grant.createdAt * 1000).toISOString().slice(0, 10),
    });
  }

  return views;
}

/** The dashboard with API tokens and connected MCP apps, and revoking an app. */
export function connectionRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // The other browser page the app opens (Settings, "Daten exportieren").
  app.route("/", exportPageRoutes());

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get(DASHBOARD_PATH, async (c) => {
    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined) return c.redirect("/login");

    c.header("Cache-Control", "no-store");

    const [grants, tokens] = await Promise.all([
      grantViews(c.env, session.userId),
      userApiTokens(c.env.DB, identityGate(c.env), session.userId),
    ]);

    return c.html(dashboardPage(grants, { ...tokens, now: Date.now() }));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/oauth/grants/:id/revoke", async (c) => {
    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined)
      return c.json(errorBody("unauthorized", "A session is required."), 401);

    // The grant key includes the user id, so another user's grant id revokes nothing.
    await oauthHelpers(c.env).revokeGrant(c.req.param("id"), session.userId);

    return c.redirect(DASHBOARD_PATH);
  });

  return app;
}
