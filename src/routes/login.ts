import { Hono } from "hono";
import { z } from "zod";
import { isSecure, LOGIN_TRANSACTION_TTL_SECONDS, oidcStateCookie } from "../auth";
import { loginPage } from "../dashboard/login";
import { deleteExpiredLoginTransactions, insertLoginTransaction } from "../db/users";
import { htmlPage, htmlResponse } from "../http";
import { findProvider, newLoginChecks, oidcVars, OidcClient, parseOidcProviders } from "../oidc";
import { providerAlias } from "../oidc-migration";
import { loginClientSchema } from "../schemas";

const StartQuerySchema = z.object({ client: loginClientSchema.default("web") });

function providerNotFound(): Response {
  return htmlResponse(
    htmlPage(
      "Unbekannte Anmeldung",
      '<p class="error">Diese Anmeldung gibt es nicht. <a href="/login">Zur Anmeldung</a></p>',
    ),
    404,
  );
}

/** A removed provider's start path keeps working for installed app builds (ADR-015). */
function aliasRedirect(target: string, url: string): Response {
  const location = "/auth/oidc/" + target + "/start" + new URL(url).search;

  return new Response(null, { status: 302, headers: { location } });
}

export function loginRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/login", (c) =>
    c.html(loginPage(parseOidcProviders(oidcVars(c.env)), c.req.query("error"))),
  );

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/auth/oidc/:provider/start", async (c) => {
    const vars = oidcVars(c.env);
    const provider = findProvider(vars, c.req.param("provider"));

    if (provider === undefined) {
      const target = providerAlias(vars, c.req.param("provider"));

      return target === undefined ? providerNotFound() : aliasRedirect(target, c.req.url);
    }

    const query = StartQuerySchema.safeParse(c.req.query());

    if (!query.success) return providerNotFound();

    const checks = newLoginChecks();
    const location = await new OidcClient(provider).authorizationUrl(checks);
    const nowIso = new Date().toISOString();

    await deleteExpiredLoginTransactions(c.env.DB, nowIso);
    await insertLoginTransaction(c.env.DB, {
      state: checks.state,
      providerId: provider.id,
      nonce: checks.nonce,
      codeVerifier: checks.verifier,
      client: query.data.client,
      createdAt: nowIso,
      expiresAt: new Date(Date.now() + LOGIN_TRANSACTION_TTL_SECONDS * 1000).toISOString(),
    });

    c.header("Set-Cookie", oidcStateCookie(checks.state, isSecure(c.req.url)), { append: true });

    return c.redirect(location);
  });

  return app;
}
