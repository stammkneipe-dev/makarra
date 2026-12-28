import { env } from "cloudflare:workers";
import { expect } from "vitest";
import { z } from "zod";
import { createApp } from "../src/app";
import { createBrowserToken, loginSessionCookie, userIdOf } from "./auth-flow";
import { CONFIRMED } from "./strava-flow";

/** The hub double reached through test/outbound.ts; no test talks to the real hub. */
export const HUB_URL = "https://strava-hub.test";
export const HUB_SECRET = "test-hub-secret-0123456789abcdef0123456789";
export const HUB_ORY_ISSUER = "https://auth.stammkneipe.dev";

const BASE = "http://localhost:8787";

export type HubEnvVars = Readonly<Record<string, string>>;

/** A request with hub mode configured over the default test bindings. */
export function hubFetch(
  vars: HubEnvVars,
  path: string,
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- RequestInit is the runtime's Request construction contract; no readonly mapping expresses it.
  init?: Readonly<RequestInit>,
): Promise<Response> {
  const target = path.startsWith("http") ? path : BASE + path;
  const request = new Request(target, { ...init, redirect: "manual" });

  return Promise.resolve(
    createApp().fetch(request, {
      ...env,
      STRAVA_HUB_URL: HUB_URL,
      STRAVA_HUB_SECRET: HUB_SECRET,
      ...vars,
    }),
  );
}

function jsonHeaders(token: string): HeadersInit {
  return { Authorization: "Bearer " + token, "content-type": "application/json" };
}

export function hubApi(
  vars: HubEnvVars,
  token: string,
  method: string,
  path: string,
  body?: string,
): Promise<Response> {
  return hubFetch(vars, path, {
    method,
    headers: body === undefined ? { Authorization: "Bearer " + token } : jsonHeaders(token),
    body,
  });
}

export function hubConnection(vars: HubEnvVars, token: string): Promise<Response> {
  return hubApi(vars, token, "GET", "/api/strava/connection");
}

export function hubExport(
  vars: HubEnvVars,
  token: string,
  sessionId: string,
  visibility = "only_me",
): Promise<Response> {
  return hubApi(
    vars,
    token,
    "POST",
    "/api/strava/exports",
    JSON.stringify({ session_id: sessionId, ...CONFIRMED, visibility }),
  );
}

export function hubPreview(vars: HubEnvVars, token: string, sessionId: string): Promise<Response> {
  return hubApi(
    vars,
    token,
    "POST",
    "/api/strava/preview",
    JSON.stringify({ session_id: sessionId, ...CONFIRMED }),
  );
}

export async function resetHub(): Promise<void> {
  const response = await fetch(HUB_URL + "/__reset", { method: "POST" });

  expect(response.status).toBe(200);
}

export async function configureHub(
  params: Readonly<Record<string, string | number | boolean>>,
): Promise<void> {
  const query = new URLSearchParams();

  for (const [key, value] of Object.entries(params)) query.set(key, String(value));

  const response = await fetch(HUB_URL + "/__config?" + query.toString(), { method: "POST" });

  expect(response.status).toBe(200);
}

export const HubRequestSchema = z.object({
  path: z.string(),
  authorization: z.string(),
  body: z.string(),
});

export const HubBodySchema = z.strictObject({
  native: z.literal(true).optional(),
  subject: z.string(),
  exportId: z.string().optional(),
  form: z.record(z.string(), z.string()).optional(),
});

export type HubBody = z.infer<typeof HubBodySchema>;

export const HubStateSchema = z.object({
  connected: z.boolean(),
  statusHttp: z.number(),
  startHttp: z.number(),
  activityHttp: z.number(),
  disconnectHttp: z.number(),
  activityMalformed: z.boolean(),
  authorizationUrl: z.string(),
  nextActivityId: z.number(),
  requests: z.array(HubRequestSchema),
});

export type HubState = z.infer<typeof HubStateSchema>;

export async function hubState(): Promise<HubState> {
  const response = await fetch(HUB_URL + "/__state");

  expect(response.status).toBe(200);

  return HubStateSchema.parse(await response.json());
}

export async function hubRequestsOf(path: string): Promise<HubState["requests"]> {
  return (await hubState()).requests.filter((request) => request.path === path);
}

export async function hubRequest(path: string, index = 0) {
  const request = (await hubRequestsOf(path))[index];

  expect(request).toBeDefined();

  return HubRequestSchema.parse(request);
}

export async function hubRequestBody(path: string, index = 0): Promise<HubBody> {
  return HubBodySchema.parse(JSON.parse((await hubRequest(path, index)).body));
}

export const ErrorSchema = z.object({
  error: z.object({ code: z.string(), details: z.object({ reason: z.string() }).optional() }),
});

export const ConnectionSchema = z.object({
  enabled: z.boolean(),
  connected: z.boolean(),
  connected_at: z.string().nullable(),
  scope: z.string().nullable(),
});

export const ExportSchema = z.object({
  export: z.object({
    id: z.string(),
    session_id: z.string(),
    sport_type: z.string(),
    visibility: z.enum(["account_default", "followers_only", "only_me"]),
    status: z.enum(["pending", "sent", "unknown", "failed"]),
    strava_activity_id: z.string().nullable(),
  }),
});

export const PreviewSchema = z.object({
  preview: z.object({
    status: z.string(),
    summary: z.object({ sport: z.string(), title: z.string(), elapsed_s: z.number() }).optional(),
  }),
});

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the runtime Response is mutable and no readonly form exists.
export async function refusal(response: Response): Promise<{ status: number; reason: string }> {
  const parsed = ErrorSchema.parse(await response.json());

  return { status: response.status, reason: parsed.error.details?.reason ?? parsed.error.code };
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the runtime Response is mutable and no readonly form exists.
export async function connectionOf(response: Response) {
  return ConnectionSchema.parse(await response.json());
}

export type HubUser = Readonly<{
  session: string;
  token: string;
  userId: string;
  orySubject: string;
}>;

/** Inserts one auth identity row for the exact issuer. */
export async function linkIdentity(userId: string, issuer: string, subject: string): Promise<void> {
  await env.DB.prepare(
    "INSERT INTO auth_identities (issuer, subject, user_id, email, linked_at)" +
      " VALUES (?1, ?2, ?3, NULL, ?4)",
  )
    .bind(issuer, subject, userId, new Date().toISOString())
    .run();
}

/** Logs in a test user, mints a bearer token and optionally links an exact Ory subject. */
export async function hubUser(
  name: string,
  options: Readonly<{ link?: boolean; issuer?: string; orySubject?: string }> = {},
): Promise<HubUser> {
  const session = await loginSessionCookie({ subject: name, email: name + "@example.com" });
  const token = await createBrowserToken(session, "Hub " + name);
  const userId = await userIdOf(name);
  const orySubject = options.orySubject ?? "ory-" + name;

  if (options.link !== false)
    await linkIdentity(userId, options.issuer ?? HUB_ORY_ISSUER, orySubject);

  return { session, token, userId, orySubject };
}
