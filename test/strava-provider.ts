import { WorkerEntrypoint } from "cloudflare:workers";

/**
 * A real Strava API double for the export flow tests: the authorize redirect, the token endpoint
 * with rotating refresh tokens, revocation, and POST /api/v3/activities. vitest.config.ts runs it
 * as an auxiliary Worker and test/outbound.ts routes www.strava.com here, so the Worker under test
 * makes ordinary fetches over the runtime and no test reaches the real Strava.
 *
 * Control endpoints on the same host reset and inspect the state:
 *   POST /__reset          fresh state
 *   POST /__mode?mode=…    "ok" | "refuse" | "server_error" | "unauthorized" | "malformed"
 *   GET  /__state          token calls, activity calls, sent forms, live tokens
 *
 * Auxiliary Workers load plain JavaScript without module resolution, so this file imports
 * nothing beyond the runtime.
 */

type Mode = "ok" | "refuse" | "server_error" | "unauthorized" | "malformed";

const MODES: readonly Mode[] = ["ok", "refuse", "server_error", "unauthorized", "malformed"];

interface Token {
  readonly athleteId: number;
  readonly refreshToken: string;
  readonly expiresAt: number;
  readonly scope: string;
}

interface Code {
  readonly athleteId: number;
  readonly scope: string;
}

interface ProviderState {
  mode: Mode;
  tokenCalls: number;
  activityCalls: number;
  nextActivityId: number;
  codes: Map<string, Code>;
  tokens: Map<string, Token>;
  activities: string[];
  revoked: string[];
}

function fresh(): ProviderState {
  return {
    mode: "ok",
    tokenCalls: 0,
    activityCalls: 0,
    nextActivityId: 21234316,
    codes: new Map(),
    tokens: new Map(),
    activities: [],
    revoked: [],
  };
}

let state: ProviderState = fresh();

const ATHLETE_ID = 4242;

type TokenJson = {
  readonly token_type: string;
  readonly access_token: string;
  readonly refresh_token: string;
  readonly expires_at: number;
  readonly expires_in: number;
  readonly scope: string;
  readonly athlete?: { readonly id: number };
};

/** Every body this provider writes; a named union, so no helper takes a broad object. */
type ProviderJson =
  | { readonly message: string }
  | TokenJson
  | { readonly id: number; readonly id_str: string; readonly name: string }
  | { readonly mode: Mode }
  | { readonly reset: boolean }
  | { readonly error: string; readonly path: string }
  | Readonly<Record<string, never>>;

function json(body: ProviderJson, status = 200): Response {
  return Response.json(body, { status });
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the provider its mutable native Request.
async function formOf(request: Request): Promise<URLSearchParams> {
  return new URLSearchParams(await request.text());
}

/** A fresh pair; the refresh token rotates, so the old one stops working. */
function issueTokens(athleteId: number, withAthlete: boolean, scope: string): TokenJson {
  const access = "access-" + crypto.randomUUID();
  const refresh = "refresh-" + crypto.randomUUID();
  const expiresAt = Date.now() + 21_600_000;

  state.tokens.set(access, { athleteId, refreshToken: refresh, expiresAt, scope });

  const base = {
    token_type: "Bearer",
    access_token: access,
    refresh_token: refresh,
    expires_at: Math.floor(expiresAt / 1000),
    expires_in: 21_600,
    scope,
  };

  return withAthlete ? { ...base, athlete: { id: athleteId } } : base;
}

function codeExchange(code: string): Response {
  const granted = state.codes.get(code);

  if (granted === undefined) return json({ message: "Bad Request" }, 400);

  state.codes.delete(code);

  return json(issueTokens(granted.athleteId, true, granted.scope));
}

function refreshExchange(oldRefresh: string): Response {
  for (const [access, token] of state.tokens) {
    if (token.refreshToken !== oldRefresh) continue;

    state.tokens.delete(access);

    return json(issueTokens(token.athleteId, false, token.scope));
  }

  return json({ message: "Bad Request" }, 400);
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the provider its mutable native Request.
async function tokenEndpoint(request: Request): Promise<Response> {
  state.tokenCalls += 1;

  const form = await formOf(request);

  if (form.get("client_id") !== "test-client" || form.get("client_secret") !== "test-secret")
    return json({ message: "Bad Request" }, 400);

  const grant = form.get("grant_type");

  if (grant === "authorization_code") return codeExchange(form.get("code") ?? "");

  if (grant === "refresh_token") return refreshExchange(form.get("refresh_token") ?? "");

  return json({ message: "Bad Request" }, 400);
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- URL is a mutable runtime object and the handler only reads it.
function authorize(url: URL): Response {
  const redirectUri = url.searchParams.get("redirect_uri") ?? "";
  const stateParam = url.searchParams.get("state") ?? "";
  const scope = url.searchParams.get("scope") ?? "";

  if (url.searchParams.get("deny") === "1")
    return Response.redirect(
      redirectUri + "?error=access_denied&state=" + encodeURIComponent(stateParam),
      302,
    );

  const code = "code-" + crypto.randomUUID();

  state.codes.set(code, { athleteId: ATHLETE_ID, scope });

  const target = new URL(redirectUri);

  target.searchParams.set("state", stateParam);
  target.searchParams.set("code", code);
  target.searchParams.set("scope", scope);

  return Response.redirect(target.toString(), 302);
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the provider its mutable native Request.
function bearerOf(request: Request): Token | undefined {
  const header = request.headers.get("authorization") ?? "";

  if (!header.startsWith("Bearer ")) return undefined;

  return state.tokens.get(header.slice("Bearer ".length));
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the provider its mutable native Request.
async function activitiesEndpoint(request: Request): Promise<Response> {
  state.activityCalls += 1;

  const token = bearerOf(request);

  if (token === undefined || token.expiresAt <= Date.now())
    return json({ message: "Authorization Error" }, 401);

  if (state.mode === "unauthorized") return json({ message: "Authorization Error" }, 401);

  if (state.mode === "server_error") return json({ message: "Internal Server Error" }, 500);

  if (state.mode === "refuse") return json({ message: "duplicate of activity 21234316" }, 400);

  if (state.mode === "malformed") return new Response("{not json", { status: 201 });

  state.activities.push(await request.text());

  const id = state.nextActivityId;

  state.nextActivityId += 1;

  return json({ id, id_str: String(id), name: "Krafttraining" }, 201);
}

function stateResponse(): Response {
  const tokens: { access: string; athleteId: number }[] = [];

  for (const [access, token] of state.tokens) tokens.push({ access, athleteId: token.athleteId });

  return Response.json({
    mode: state.mode,
    tokenCalls: state.tokenCalls,
    activityCalls: state.activityCalls,
    activities: state.activities,
    revoked: state.revoked,
    tokens,
    codes: state.codes.size,
  });
}

export class StravaProvider extends WorkerEntrypoint {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the entrypoint its mutable native Request.
  public override async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname === "/oauth/authorize" && request.method === "GET") return authorize(url);

    if (url.pathname === "/oauth/token" && request.method === "POST") return tokenEndpoint(request);

    if (url.pathname === "/oauth/revoke" && request.method === "POST") {
      const form = await formOf(request);
      const access = form.get("access_token") ?? "";

      state.revoked.push(access);
      state.tokens.delete(access);

      return json({});
    }

    if (url.pathname === "/api/v3/activities" && request.method === "POST")
      return activitiesEndpoint(request);

    if (url.pathname === "/__reset" && request.method === "POST") {
      state = fresh();

      return json({ reset: true });
    }

    if (url.pathname === "/__mode" && request.method === "POST") {
      const named = MODES.find((mode) => mode === url.searchParams.get("mode"));

      state.mode = named ?? "ok";

      return json({ mode: state.mode });
    }

    if (url.pathname === "/__state" && request.method === "GET") return stateResponse();

    return json({ error: "not_found", path: url.pathname }, 404);
  }
}
