import { Hono } from "hono";
import type { Context } from "hono";
import { digestEqual, isSecure, sessionUser } from "../auth";
import { saveStravaConnection } from "../db/strava";
import { notFoundPage } from "../dashboard/not-found";
import {
  beginStravaTransaction,
  clearedStravaStateCookie,
  completeStravaTransaction,
  readStravaStateCookie,
  stravaStateCookie,
} from "../services/strava-connect";
import { exchangeStravaCode } from "../services/strava";
import {
  disconnectStravaForFeature,
  startStravaHubForFeature,
  stravaFeatureFor,
} from "../services/strava-access";
import { encryptStravaToken } from "../strava-crypto";
import { STRAVA_SCOPE, stravaConfig, stravaIntegration, stravaRedirectUri } from "../strava-config";
import type { StravaConfig } from "../strava-config";

type Client = "web" | "ios" | "android";

type StravaContext = Context<{ Bindings: Env }>;

function clientOf(query: string | undefined): Client {
  return query === "ios" || query === "android" ? query : "web";
}

/** Where the callback returns: the dashboard for the web, the app's own scheme otherwise. */
function returnTarget(client: Client, status: string): string {
  if (client === "web") return "/dashboard?strava=" + status + "#konto";

  return "makarra://strava/connected?status=" + status;
}

type CallbackInput = Readonly<{
  db: Readonly<D1Database>;
  config: StravaConfig;
  cookieHeader: string | null;
  state: string;
  code: string;
  providerError: string | undefined;
  userId: string;
}>;

/** Verifies the state, exchanges the code and stores the encrypted pair; returns a status word. */
async function finishCallback(input: CallbackInput): Promise<string> {
  const cookie = readStravaStateCookie(input.cookieHeader);

  if (cookie === undefined) return "invalid_state";

  const sameState = await digestEqual(cookie.state, input.state);

  if (!sameState) return "invalid_state";

  const claim = await completeStravaTransaction(input.db, input.state, input.userId, Date.now());

  if (claim.kind === "invalid") return "invalid_state";

  if (input.providerError !== undefined || input.code === "") return "denied";

  const exchanged = await exchangeStravaCode(input.config, input.code);

  if (exchanged.kind !== "ok" || exchanged.tokens.athlete === undefined) return "exchange_failed";

  // Only activity:write is accepted; a broader grant is refused before anything is stored.
  const scope = exchanged.tokens.scope ?? STRAVA_SCOPE;

  if (
    !scope
      .split(",")
      .map((part) => part.trim())
      .includes(STRAVA_SCOPE)
  )
    return "scope_missing";

  await saveStravaConnection(input.db, {
    userId: input.userId,
    athleteId: exchanged.tokens.athlete.id,
    scope: STRAVA_SCOPE,
    accessToken: await encryptStravaToken(input.config, exchanged.tokens.access_token),
    refreshToken: await encryptStravaToken(input.config, exchanged.tokens.refresh_token),
    expiresAt: new Date(exchanged.tokens.expires_at * 1000).toISOString(),
    connectedAt: new Date().toISOString(),
  });

  return "connected";
}

/** Starts the browser authorization: hub redirect in hub mode, one-time state in legacy mode. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
async function connectHandler(c: StravaContext): Promise<Response> {
  const integration = stravaIntegration(c.env);

  if (integration.kind === "off") return c.html(notFoundPage(), 404);

  const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

  if (session === undefined) return c.redirect("/login");

  if (integration.kind === "hub") {
    const feature = await stravaFeatureFor(c.env, session.userId);

    if (feature.kind !== "hub") return c.html(notFoundPage(), 404);

    const started = await startStravaHubForFeature(
      feature,
      clientOf(c.req.query("client")) !== "web",
    );

    if (started.kind !== "ok") return c.html("Strava ist gerade nicht erreichbar.", 502);

    c.header("Cache-Control", "no-store");

    return c.redirect(started.authorizationUrl);
  }

  const config = integration.config;
  const client = clientOf(c.req.query("client"));
  const state = await beginStravaTransaction(c.env.DB, session.userId, client, Date.now());

  c.header("Set-Cookie", stravaStateCookie(state, client, isSecure(c.req.url)), { append: true });

  const authorize = new URL("https://www.strava.com/oauth/authorize");

  authorize.searchParams.set("client_id", config.clientId);
  authorize.searchParams.set("redirect_uri", stravaRedirectUri(config, c.req.url));
  authorize.searchParams.set("response_type", "code");
  authorize.searchParams.set("approval_prompt", "auto");
  authorize.searchParams.set("scope", STRAVA_SCOPE);
  authorize.searchParams.set("state", state);

  return c.redirect(authorize.toString());
}

/** The Strava callback: code exchange stays in the Worker, the answer returns to web or app. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
async function callbackHandler(c: StravaContext): Promise<Response> {
  const config = stravaConfig(c.env);

  if (config === undefined) return c.html(notFoundPage(), 404);

  const cookieHeader = c.req.raw.headers.get("Cookie");
  const client = readStravaStateCookie(cookieHeader)?.client ?? "web";
  const session = await sessionUser(c.env.DB, cookieHeader);

  c.header("Set-Cookie", clearedStravaStateCookie(isSecure(c.req.url)), { append: true });

  if (session === undefined) return c.redirect("/login");

  const status = await finishCallback({
    db: c.env.DB,
    config,
    cookieHeader,
    state: c.req.query("state") ?? "",
    code: c.req.query("code") ?? "",
    providerError: c.req.query("error"),
    userId: session.userId,
  });

  return c.redirect(returnTarget(client, status));
}

/** Disconnects: hub clears the grant, legacy revokes and deletes tokens; both settle waits. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
async function disconnectHandler(c: StravaContext): Promise<Response> {
  if (stravaIntegration(c.env).kind === "off") return c.html(notFoundPage(), 404);

  const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

  if (session === undefined) return c.redirect("/login");

  const feature = await stravaFeatureFor(c.env, session.userId);

  if (feature.kind === "off") return c.html(notFoundPage(), 404);

  const disconnected = await disconnectStravaForFeature(feature, session.userId);

  if (feature.kind === "hub")
    return c.redirect(
      disconnected ? "/dashboard?strava=disconnected#konto" : "/dashboard?strava=unavailable#konto",
    );

  return c.redirect("/dashboard?strava=disconnected#konto");
}

/** The browser OAuth flow: connect, callback, disconnect. */
export function stravaConnectRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/strava/connect", (c) => connectHandler(c));
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/strava/callback", (c) => callbackHandler(c));
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/strava/disconnect", (c) => disconnectHandler(c));

  return app;
}
