import { Hono } from "hono";
import { z } from "zod";
import {
  clearedOidcStateCookie,
  clearedSessionCookie,
  isSecure,
  issueSession,
  LOGIN_TRANSACTION_TTL_SECONDS,
  loginIdentity,
  mintApiToken,
  oidcStateCookie,
  readCookie,
  resolveUserIdentity,
  SESSION_COOKIE,
  sessionUser,
  sessionCookie,
  sha256Hex,
  stateBoundToBrowser,
} from "../auth";
import type { LoginClient } from "../db/users";
import {
  deleteExpiredLoginTransactions,
  deleteSession,
  findApiToken,
  insertApiToken,
  insertLoginTransaction,
  revokeApiToken,
  takeLoginTransaction,
} from "../db/users";
import {
  errorBody,
  escapeHtml,
  htmlPage,
  htmlResponse,
  loginRedirect,
  validationError,
} from "../http";
import { findProvider, newLoginChecks, oidcVars, OidcClient, parseOidcProviders } from "../oidc";
import { loginClientSchema, tokenNameSchema, zodIssues } from "../schemas";
import { appHandoffRedirect } from "./app-login";

const CallbackQuerySchema = z.object({ state: z.string().min(1), code: z.string().min(1) });
const StartQuerySchema = z.object({ client: loginClientSchema.default("web") });

// Fixed German texts per error reason; the raw query value is never reflected.
const LOGIN_ERROR_TEXTS = new Map<string, string>([
  ["email_not_verified", "Die E-Mail-Adresse ist nicht verifiziert."],
  ["expired", "Die Anmeldung ist abgelaufen. Bitte erneut versuchen."],
  ["invalid_callback", "Ungültige Anmeldungsrückmeldung."],
  ["provider", "Der Login-Provider hat die Anmeldung abgelehnt."],
  ["state", "Die Anmeldung konnte nicht zugeordnet werden. Bitte erneut versuchen."],
]);

function loginErrorHint(reason: string | undefined): string {
  if (reason === undefined) return "";

  const text = LOGIN_ERROR_TEXTS.get(reason) ?? "Anmeldung fehlgeschlagen.";

  return '<p class="error">' + escapeHtml(text) + "</p>";
}

function newTokenPage(token: string): string {
  // The value is shown exactly once; D1 keeps only its SHA-256 hash.
  return htmlPage(
    "Neuer API-Token",
    "<h1>Neuer API-Token</h1><p>Token einmalig kopieren:</p><code>" + escapeHtml(token) + "</code>",
  );
}

function providerNotFound(): Response {
  return htmlResponse(
    htmlPage("Unbekannter Login-Provider", '<p class="error">Unbekannter Login-Provider.</p>'),
    404,
  );
}

export function pageRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  app.route("/", loginRoutes());
  app.route("/", startRoutes());
  app.route("/", callbackRoutes());
  app.route("/", sessionRoutes());
  app.route("/", tokenFormRoutes());

  return app;
}

function loginRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/login", (c) => {
    // Provider ids are schema-validated word characters, so they are safe inside the href.
    const buttons = parseOidcProviders(oidcVars(c.env))
      .map(
        (provider) =>
          '<p><a href="/auth/oidc/' +
          provider.id +
          '/start">' +
          escapeHtml(provider.displayName) +
          "</a></p>",
      )
      .join("");

    return c.html(htmlPage("Anmeldung", loginErrorHint(c.req.query("error")) + buttons));
  });

  return app;
}

function startRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/auth/oidc/:provider/start", async (c) => {
    const provider = findProvider(oidcVars(c.env), c.req.param("provider"));

    if (provider === undefined) return providerNotFound();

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

/** Where a verified identity goes: the browser gets a session cookie, the app a handoff code. */
async function finishLogin(
  db: Readonly<D1Database>,
  userId: string,
  client: LoginClient,
  url: string,
): Promise<Response> {
  const secure = isSecure(url);
  const nowIso = new Date().toISOString();
  const headers = new Headers();

  headers.append("Set-Cookie", clearedOidcStateCookie(secure));

  if (client === "ios") {
    headers.set("location", await appHandoffRedirect(db, userId, nowIso));
  } else {
    headers.append("Set-Cookie", sessionCookie(await issueSession(db, userId, nowIso), secure));
    headers.set("location", "/");
  }

  return new Response(null, { status: 302, headers });
}

function callbackRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/auth/oidc/:provider/callback", async (c) => {
    const provider = findProvider(oidcVars(c.env), c.req.param("provider"));

    if (provider === undefined) return loginRedirect("invalid_callback");

    const query = CallbackQuerySchema.safeParse(c.req.query());

    if (!query.success) return loginRedirect("invalid_callback");

    const bound = await stateBoundToBrowser(c.req.raw.headers.get("Cookie"), query.data.state);

    if (!bound) return loginRedirect("state");

    const nowIso = new Date().toISOString();
    const transaction = await takeLoginTransaction(c.env.DB, query.data.state, nowIso);

    if (transaction === undefined || transaction.providerId !== provider.id)
      return loginRedirect("expired");

    const identity = await loginIdentity(c.req.url, provider, query.data.state, transaction);

    if (identity === null) return loginRedirect("provider");

    const resolution = await resolveUserIdentity(
      c.env.DB,
      identity,
      provider.requireEmailVerified,
      nowIso,
    );

    if (resolution.kind === "email_not_verified") return loginRedirect("email_not_verified");

    return finishLogin(c.env.DB, resolution.userId, transaction.client, c.req.url);
  });

  return app;
}

function sessionRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/logout", async (c) => {
    const token = readCookie(c.req.raw.headers.get("Cookie"), SESSION_COOKIE);

    if (token !== undefined) await deleteSession(c.env.DB, await sha256Hex(token));

    c.header("Set-Cookie", clearedSessionCookie(isSecure(c.req.url)), { append: true });

    return c.redirect("/login");
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/", async (c) => {
    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined) return c.redirect("/login");

    return c.html(
      htmlPage(
        "Makarra",
        "<h1>Makarra</h1>" +
          "<h2>API-Token</h2>" +
          '<form method="post" action="/tokens">' +
          '<label>Name <input name="name" required maxlength="80" value="iPhone"></label> ' +
          '<button type="submit">Token anlegen</button></form>' +
          '<form method="post" action="/logout"><button type="submit">Abmelden</button></form>',
      ),
    );
  });

  return app;
}

function tokenFormRoutes(): Hono<{ Bindings: Env }> {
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

    const token = mintApiToken();
    await insertApiToken(c.env.DB, {
      tokenHash: await sha256Hex(token),
      userId: session.userId,
      name: name.data,
      createdAt: new Date().toISOString(),
    });

    c.header("Cache-Control", "no-store");

    return c.html(newTokenPage(token));
  });

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/tokens/:id/revoke", async (c) => {
    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined)
      return c.json(errorBody("unauthorized", "A session is required."), 401);

    const id = c.req.param("id");
    const row = await findApiToken(c.env.DB, id, session.userId);

    if (row === undefined) return c.json(errorBody("not_found", "No such token."), 404);

    await revokeApiToken(c.env.DB, id, new Date().toISOString());

    return c.redirect("/");
  });

  return app;
}
