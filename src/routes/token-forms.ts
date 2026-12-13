import { Hono } from "hono";
import { createApiToken, revokeUserApiToken } from "../api-keys";
import { sessionUser } from "../auth";
import { errorBody, htmlPage, htmlResponse, validationError } from "../http";
import { newTokenPage } from "../dashboard/new-token";
import { identityGate } from "../identity-gate";
import { tokenNameSchema, zodIssues } from "../schemas";
import { DASHBOARD_PATH } from "./login-finish";

/** The identity gate is down: nothing was issued or revoked, and trying again later is safe. */
function gateDownPage(): Response {
  return htmlResponse(
    htmlPage(
      "Gerade nicht möglich",
      "<h1>Gerade nicht möglich</h1><p>Der Anmeldedienst ist nicht erreichbar. Bitte in einer " +
        `Minute noch einmal versuchen.</p><p><a href="${DASHBOARD_PATH}">Zurück zur Übersicht</a></p>`,
    ),
    503,
  );
}

/** The dashboard's token forms: issue an stk_ key, revoke a key of either kind. */
export function tokenFormRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/tokens", async (c) => {
    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined)
      return c.json(errorBody("unauthorized", "A session is required."), 401);

    const form = await c.req.parseBody();
    const name = tokenNameSchema.safeParse(form["name"]);

    if (!name.success)
      return c.json(validationError("Invalid token name.", zodIssues(name.error.issues)), 400);

    const created = await createApiToken(identityGate(c.env), session.userId, name.data);

    if (created.kind === "unavailable") return gateDownPage();

    c.header("Cache-Control", "no-store");

    return c.html(newTokenPage(created.value.token, created.value.expires_at));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/tokens/:id/revoke", async (c) => {
    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined)
      return c.json(errorBody("unauthorized", "A session is required."), 401);

    const id = c.req.param("id");
    const outcome = await revokeUserApiToken(c.env.DB, identityGate(c.env), session.userId, id);

    if (outcome === "not_found") return c.json(errorBody("not_found", "No such token."), 404);

    if (outcome === "unavailable") return gateDownPage();

    return c.redirect(DASHBOARD_PATH);
  });

  return app;
}
