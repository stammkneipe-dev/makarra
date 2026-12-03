import { AuthorizationError, CimdFetchError } from "@cloudflare/workers-oauth-provider";
import { Hono } from "hono";
import { z } from "zod";
import {
  digestEqual,
  isSecure,
  oauthReturnCookie,
  readCookie,
  SESSION_COOKIE,
  sessionUser,
  sha256Hex,
} from "../auth";
import { consentPage, oauthErrorPage } from "../dashboard/consent";
import { AUTHORIZE_PATH, oauthHelpers } from "../oauth";
import type { OidcProviderConfig } from "../oidc";
import { oidcVars, parseOidcProviders } from "../oidc";

const ConsentFormSchema = z.object({
  handle: z.string().min(1).max(200),
  csrf: z.string().length(64),
  decision: z.enum(["allow", "deny"]),
});

/** A hidden form value only the session's own browser can know: the session token never leaves the cookie. */
function csrfToken(cookieHeader: string | null, handle: string): Promise<string> {
  return sha256Hex(
    "oauth-consent:" + (readCookie(cookieHeader, SESSION_COOKIE) ?? "") + ":" + handle,
  );
}

function errorPage(message: string, status: 400 | 401): Response {
  return new Response(oauthErrorPage(message), {
    status,
    headers: { "content-type": "text/html; charset=utf-8", "cache-control": "no-store" },
  });
}

/** Expected failures are shown on our page; a redirect is used only when the library vouches for it. */
function authorizationFailure(error: Readonly<Error>): Response {
  if (error instanceof AuthorizationError && error.redirectTo !== undefined)
    return new Response(null, { status: 302, headers: { location: error.redirectTo } });

  if (error instanceof AuthorizationError) return errorPage(error.description, 400);

  if (error instanceof CimdFetchError)
    return errorPage("Die App konnte nicht geprüft werden.", 400);

  // A bug or a KV outage, not the user's doing: app.onError answers 500.
  throw new Error("OAuth authorization failed.", { cause: error });
}

/** Keeps the pending request in a short-lived cookie and sends the browser through the OIDC login. */
function loginFirst(providers: readonly OidcProviderConfig[], url: string): Response {
  const only = providers.length === 1 ? providers[0] : undefined;
  const location = only === undefined ? "/login" : "/auth/oidc/" + only.id + "/start";
  const query = new URL(url).search.slice(1);

  return new Response(null, {
    status: 302,
    headers: { location, "set-cookie": oauthReturnCookie(query, isSecure(url)) },
  });
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the library reads OAUTH_KV from the runtime's mutable Env and Request types.
async function showConsent(env: Env, request: Request): Promise<Response> {
  const cookieHeader = request.headers.get("Cookie");
  const helpers = oauthHelpers(env);
  const authRequest = await helpers.parseAuthRequest(request);

  if ((await sessionUser(env.DB, cookieHeader)) === undefined)
    return loginFirst(parseOidcProviders(oidcVars(env)), request.url);

  const details = await helpers.describeConsent(authRequest);
  const consent = await helpers.beginConsent(authRequest);

  consent.headers.set("content-type", "text/html; charset=utf-8");
  consent.headers.set("cache-control", "no-store");

  const page = consentPage({
    clientName: details.clientName,
    redirectHost: details.redirectHost,
    redirectIsLoopback: details.redirectIsLoopback,
    handle: consent.handle,
    csrf: await csrfToken(cookieHeader, consent.handle),
  });

  return new Response(page, { headers: consent.headers });
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the library reads OAUTH_KV from the runtime's mutable Env and Request types.
async function decide(env: Env, request: Request): Promise<Response> {
  const cookieHeader = request.headers.get("Cookie");
  const session = await sessionUser(env.DB, cookieHeader);

  if (session === undefined) return errorPage("Bitte zuerst anmelden.", 401);

  const form = ConsentFormSchema.safeParse(Object.fromEntries(await request.formData()));

  if (!form.success) return errorPage("Ungültige Anfrage.", 400);

  const bound = await digestEqual(form.data.csrf, await csrfToken(cookieHeader, form.data.handle));

  if (!bound) return errorPage("Die Anfrage gehört zu einer anderen Anmeldung.", 400);

  const helpers = oauthHelpers(env);

  if (form.data.decision === "deny") {
    const denied = await helpers.denyConsent(request, form.data.handle);

    return new Response(null, { status: 302, headers: denied.headers });
  }

  const approved = await helpers.approveConsent(request, form.data.handle);

  const { redirectTo } = await helpers.completeAuthorization({
    request: approved.request,
    userId: session.userId,
    metadata: {},
    scope: approved.request.scope,
    props: { userId: session.userId },
  });

  approved.headers.set("location", redirectTo);

  return new Response(null, { status: 302, headers: approved.headers });
}

/** GET shows the consent page (after the OIDC login), POST records Erlauben or Ablehnen. */
export function oauthAuthorizeRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get(AUTHORIZE_PATH, (c) => showConsent(c.env, c.req.raw).catch(authorizationFailure));

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post(AUTHORIZE_PATH, (c) => decide(c.env, c.req.raw).catch(authorizationFailure));

  return app;
}
