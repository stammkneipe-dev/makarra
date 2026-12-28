import { WorkerEntrypoint } from "cloudflare:workers";

/**
 * A small shared Strava hub double for the hub-mode tests. The Worker under test reaches it through
 * test/outbound.ts; nothing leaves the machine. It records every /v1 request (auth header and raw
 * body) and lets a test override the status code per endpoint and the connection state.
 *
 * Control endpoints on the same host:
 *   POST /__reset
 *   POST /__config?connected=1|0&statusHttp=..&startHttp=..&activityHttp=..&disconnectHttp=..&activityMalformed=1|0&authorizationUrl=..
 *   GET  /__state
 *
 * Auxiliary Workers load plain JavaScript without module resolution, so this file imports nothing
 * beyond the runtime.
 */

interface HubRequest {
  readonly path: string;
  readonly authorization: string;
  readonly body: string;
}

interface HubState {
  connected: boolean;
  statusHttp: number;
  startHttp: number;
  activityHttp: number;
  disconnectHttp: number;
  activityMalformed: boolean;
  authorizationUrl: string;
  nextActivityId: number;
  requests: HubRequest[];
}

function fresh(): HubState {
  return {
    connected: true,
    statusHttp: 200,
    startHttp: 200,
    activityHttp: 200,
    disconnectHttp: 200,
    activityMalformed: false,
    authorizationUrl: "https://strava-hub.test/connect?ticket=test-ticket",
    nextActivityId: 7001,
    requests: [],
  };
}

let state: HubState = fresh();

function errorFor(status: number): Response {
  return Response.json({ error: "hub_error" }, { status });
}

function parseStatus(value: string | null, fallback: number): number {
  if (value === null) return fallback;

  const parsed = Number(value);

  return Number.isInteger(parsed) ? parsed : fallback;
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- URL is a mutable runtime object and the handler only reads it.
function configure(url: URL): Response {
  const connected = url.searchParams.get("connected");
  const malformed = url.searchParams.get("activityMalformed");
  const authorizationUrl = url.searchParams.get("authorizationUrl");

  if (connected !== null) state.connected = connected === "1" || connected === "true";

  if (malformed !== null) state.activityMalformed = malformed === "1" || malformed === "true";

  if (authorizationUrl !== null) state.authorizationUrl = authorizationUrl;

  state.statusHttp = parseStatus(url.searchParams.get("statusHttp"), state.statusHttp);
  state.startHttp = parseStatus(url.searchParams.get("startHttp"), state.startHttp);
  state.activityHttp = parseStatus(url.searchParams.get("activityHttp"), state.activityHttp);
  state.disconnectHttp = parseStatus(url.searchParams.get("disconnectHttp"), state.disconnectHttp);

  return Response.json({ configured: true });
}

function statusReply(): Response {
  if (state.statusHttp !== 200) return errorFor(state.statusHttp);

  return Response.json(
    state.connected
      ? { status: "connected", athleteId: "4242", accessExpiresAt: "2026-12-21T18:00:00.000Z" }
      : { status: "disconnected" },
  );
}

function startReply(): Response {
  if (state.startHttp !== 200) return errorFor(state.startHttp);

  return Response.json({ authorizationUrl: state.authorizationUrl });
}

function disconnectReply(): Response {
  if (state.disconnectHttp !== 200) return errorFor(state.disconnectHttp);

  state.connected = false;

  return Response.json({ status: "disconnected" });
}

function activityReply(): Response {
  if (state.activityHttp !== 200) return errorFor(state.activityHttp);

  if (!state.connected) return errorFor(409);

  if (state.activityMalformed) return new Response("{not json", { status: 200 });

  const activityId = String(state.nextActivityId);

  state.nextActivityId += 1;

  return Response.json({ status: "sent", activityId });
}

function v1Reply(path: string): Response {
  if (path === "/v1/status") return statusReply();

  if (path === "/v1/start") return startReply();

  if (path === "/v1/disconnect") return disconnectReply();

  if (path === "/v1/activity") return activityReply();

  return Response.json({ error: "not_found", path }, { status: 404 });
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- URL is a mutable runtime object and the handler only reads it.
function control(url: URL, request: Request): Response | undefined {
  if (url.pathname === "/__reset" && request.method === "POST") {
    state = fresh();

    return Response.json({ reset: true });
  }

  if (url.pathname === "/__config" && request.method === "POST") return configure(url);

  if (url.pathname === "/__state" && request.method === "GET") return Response.json(state);

  return undefined;
}

export class HubProvider extends WorkerEntrypoint {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the Workers runtime hands the entrypoint its mutable native Request.
  public override async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);

    if (url.pathname.startsWith("/__")) {
      const handled = control(url, request);

      if (handled !== undefined) return handled;
    }

    if (!url.pathname.startsWith("/v1/") || request.method !== "POST")
      return Response.json({ error: "not_found", path: url.pathname }, { status: 404 });

    const body = await request.text();

    state.requests.push({
      path: url.pathname,
      authorization: request.headers.get("authorization") ?? "",
      body,
    });

    return v1Reply(url.pathname);
  }
}
