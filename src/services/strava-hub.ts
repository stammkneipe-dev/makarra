import { findOryIdentityId } from "../db/ory-identity";
import { markPendingStravaExportsUnknown } from "../db/strava";
import type { StravaActivityForm } from "../domain/strava-activity-form";
import { STRAVA_ORY_ISSUER, stravaHubConfig } from "../strava-config";
import type { StravaEnv, StravaHubConfig } from "../strava-config";
import {
  stravaHubActivityResponseSchema,
  stravaHubDisconnectResponseSchema,
  stravaHubStartResponseSchema,
  stravaHubStatusResponseSchema,
} from "../strava-schemas";
import type { StravaFetch } from "./strava";

/** The shared hub client; every call uses the server-only app secret and the Ory subject. */
export type StravaHubDeps = Readonly<{
  db: Readonly<D1Database>;
  config: StravaHubConfig;
  fetch: StravaFetch;
  now: () => number;
}>;

const STATUS_TIMEOUT_MS = 5_000;
const START_TIMEOUT_MS = 5_000;
const ACTIVITY_TIMEOUT_MS = 15_000;
const DISCONNECT_TIMEOUT_MS = 5_000;

export type HubErrorReason =
  | "invalid"
  | "unauthorized"
  | "forbidden"
  | "reconnect"
  | "refused"
  | "rate_limit"
  | "unknown"
  | "unavailable";

function reasonOf(status: number): HubErrorReason {
  switch (status) {
    case 400:
      return "invalid";
    case 401:
      return "unauthorized";
    case 403:
      return "forbidden";
    case 409:
      return "reconnect";
    case 422:
      return "refused";
    case 429:
      return "rate_limit";
    case 503:
      return "unavailable";
    default:
      return "unknown";
  }
}

type HubHttpResult =
  | { readonly kind: "ok"; readonly response: Response }
  | { readonly kind: "error"; readonly reason: HubErrorReason }
  | { readonly kind: "transport" };

type HubRequestBody =
  | Readonly<{ subject: string; native?: true }>
  | Readonly<{ subject: string; exportId: string; form: Readonly<Record<string, string>> }>;

/** One POST to the hub; never logs bodies, secrets or tickets, never retries a write. */
async function postHub(
  deps: Readonly<StravaHubDeps>,
  path: string,
  body: HubRequestBody,
  timeoutMs: number,
): Promise<HubHttpResult> {
  const request = new Request(deps.config.url + path, {
    method: "POST",
    headers: {
      authorization: "Bearer " + deps.config.secret,
      "content-type": "application/json",
      accept: "application/json",
    },
    body: JSON.stringify(body),
  });

  const fetchImpl = deps.fetch;

  try {
    const response = await fetchImpl(
      new Request(request, { signal: AbortSignal.timeout(timeoutMs) }),
    );

    if (!response.ok) return { kind: "error", reason: reasonOf(response.status) };

    return { kind: "ok", response };
  } catch {
    return { kind: "transport" };
  }
}

/** The hub dependencies when the shared mode is configured. */
export function stravaHubDeps(
  env: Readonly<{ DB: Readonly<D1Database> } & StravaEnv>,
  now: () => number = Date.now,
): StravaHubDeps | undefined {
  const config = stravaHubConfig(env);

  return config === undefined ? undefined : { db: env.DB, config, fetch, now };
}

/** The user's Ory subject from the exact issuer; never email, local id or browser input. */
export function hubSubject(
  deps: Readonly<StravaHubDeps>,
  userId: string,
): Promise<string | undefined> {
  return findOryIdentityId(deps.db, STRAVA_ORY_ISSUER, userId);
}

export type HubStatusResult =
  | { readonly kind: "connected"; readonly athleteId: string; readonly accessExpiresAt: string }
  | { readonly kind: "disconnected" }
  | { readonly kind: "reconnect" }
  | { readonly kind: "error"; readonly reason: HubErrorReason };

export async function hubStatus(
  deps: Readonly<StravaHubDeps>,
  subject: string,
): Promise<HubStatusResult> {
  const result = await postHub(deps, "/v1/status", { subject }, STATUS_TIMEOUT_MS);

  if (result.kind === "transport") return { kind: "error", reason: "unavailable" };

  if (result.kind === "error")
    return result.reason === "reconnect"
      ? { kind: "reconnect" }
      : { kind: "error", reason: result.reason };

  try {
    const parsed = stravaHubStatusResponseSchema.safeParse(await result.response.json());

    if (!parsed.success) return { kind: "error", reason: "unknown" };

    if (parsed.data.status === "disconnected") return { kind: "disconnected" };

    return {
      kind: "connected",
      athleteId: parsed.data.athleteId,
      accessExpiresAt: parsed.data.accessExpiresAt,
    };
  } catch {
    return { kind: "error", reason: "unknown" };
  }
}

export type HubStartResult =
  | { readonly kind: "ok"; readonly authorizationUrl: string }
  | { readonly kind: "error"; readonly reason: HubErrorReason };

/** The hub must return its own /connect URL; anything else is refused, never opened. */
function validAuthorizationUrl(
  value: string,
  config: Readonly<StravaHubConfig>,
): string | undefined {
  try {
    const url = new URL(value);

    if (url.origin !== config.origin) return undefined;

    if (url.username !== "" || url.password !== "" || url.hash !== "") return undefined;

    if (url.pathname !== "/connect") return undefined;

    if ((url.searchParams.get("ticket") ?? "") === "") return undefined;

    return url.toString();
  } catch {
    return undefined;
  }
}

export async function hubStart(
  deps: Readonly<StravaHubDeps>,
  subject: string,
  native: boolean,
): Promise<HubStartResult> {
  const result = await postHub(
    deps,
    "/v1/start",
    native ? { subject, native } : { subject },
    START_TIMEOUT_MS,
  );

  if (result.kind === "transport") return { kind: "error", reason: "unavailable" };

  if (result.kind === "error") return { kind: "error", reason: result.reason };

  try {
    const parsed = stravaHubStartResponseSchema.safeParse(await result.response.json());

    if (!parsed.success) return { kind: "error", reason: "unknown" };

    const authorizationUrl = validAuthorizationUrl(parsed.data.authorizationUrl, deps.config);

    return authorizationUrl === undefined
      ? { kind: "error", reason: "unknown" }
      : { kind: "ok", authorizationUrl };
  } catch {
    return { kind: "error", reason: "unknown" };
  }
}

export async function hubDisconnect(
  deps: Readonly<StravaHubDeps>,
  subject: string,
): Promise<boolean> {
  const result = await postHub(deps, "/v1/disconnect", { subject }, DISCONNECT_TIMEOUT_MS);

  if (result.kind !== "ok") return false;

  try {
    return stravaHubDisconnectResponseSchema.safeParse(await result.response.json()).success;
  } catch {
    return false;
  }
}

/** Clears the hub grant, then settles pending exports locally so none is sent again. */
export async function disconnectStravaHub(
  deps: Readonly<StravaHubDeps>,
  subject: string,
  userId: string,
): Promise<boolean> {
  const disconnected = await hubDisconnect(deps, subject);

  if (!disconnected) return false;

  await markPendingStravaExportsUnknown(deps.db, userId, new Date(deps.now()).toISOString());

  return true;
}

export type HubActivityResult =
  | { readonly kind: "sent"; readonly activityId: string }
  | { readonly kind: "refused" }
  | { readonly kind: "reconnect" }
  | { readonly kind: "unavailable" }
  | { readonly kind: "unknown" };

/**
 * One export write. The stable session id is the exportId; an ambiguous answer, transport error
 * or malformed success is unknown and must never be sent again.
 */
export async function hubActivity(
  deps: Readonly<StravaHubDeps>,
  subject: string,
  exportId: string,
  form: Readonly<StravaActivityForm>,
): Promise<HubActivityResult> {
  if (exportId.length === 0 || exportId.length > 160) return { kind: "refused" };

  const payload = { subject, exportId, form: Object.fromEntries(form) };
  const result = await postHub(deps, "/v1/activity", payload, ACTIVITY_TIMEOUT_MS);

  if (result.kind === "transport") return { kind: "unknown" };

  if (result.kind === "error") {
    switch (result.reason) {
      case "invalid":
      case "refused":
        return { kind: "refused" };
      case "reconnect":
        return { kind: "reconnect" };
      case "unauthorized":
      case "forbidden":
      case "rate_limit":
      case "unavailable":
        return { kind: "unavailable" };
      case "unknown":
        return { kind: "unknown" };
      default:
        return { kind: "unknown" };
    }
  }

  try {
    const parsed = stravaHubActivityResponseSchema.safeParse(await result.response.json());

    return parsed.success
      ? { kind: "sent", activityId: parsed.data.activityId }
      : { kind: "unknown" };
  } catch {
    return { kind: "unknown" };
  }
}
