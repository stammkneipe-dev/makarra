import { stravaActivityResponseSchema, stravaTokenResponseSchema } from "../strava-schemas";
import type { StravaTokenResponse } from "../strava-schemas";
import type { StravaConfig } from "../strava-config";
import type { StravaActivityForm } from "../domain/strava-activity-form";
import { encodeStravaActivityForm } from "../domain/strava-activity-form";

/** The platform fetch, or a recording double in a test; no call site reaches Strava directly. */
export type StravaFetch = typeof fetch;

const AUTHORIZE_URL = "https://www.strava.com/oauth/authorize";
const TOKEN_URL = "https://www.strava.com/oauth/token";
const REVOKE_URL = "https://www.strava.com/oauth/revoke";
const ACTIVITIES_URL = "https://www.strava.com/api/v3/activities";

const TOKEN_TIMEOUT_MS = 10_000;
const ACTIVITY_TIMEOUT_MS = 15_000;

/** The browser authorization URL: exactly activity:write and the one-time state. */
export function stravaAuthorizeUrl(
  config: Readonly<StravaConfig>,
  redirectUri: string,
  state: string,
): string {
  const url = new URL(AUTHORIZE_URL);

  url.searchParams.set("client_id", config.clientId);
  url.searchParams.set("redirect_uri", redirectUri);
  url.searchParams.set("response_type", "code");
  url.searchParams.set("approval_prompt", "auto");
  url.searchParams.set("scope", "activity:write");
  url.searchParams.set("state", state);

  return url.toString();
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the runtime Request is mutable and no readonly form is accepted by new Request.
function withTimeout(request: Request, ms: number): Request {
  return new Request(request, { signal: AbortSignal.timeout(ms) });
}

export type StravaTokenResult =
  | { readonly kind: "ok"; readonly tokens: StravaTokenResponse }
  | { readonly kind: "refused" }
  | { readonly kind: "unknown" };

/** Parses the token endpoint once; a malformed answer is a refusal, never a stored token. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the runtime Response is mutable and no readonly form exists.
async function tokenResponse(response: Response): Promise<StravaTokenResult> {
  if (!response.ok) return { kind: "refused" };

  try {
    const parsed = stravaTokenResponseSchema.safeParse(await response.json());

    return parsed.success ? { kind: "ok", tokens: parsed.data } : { kind: "refused" };
  } catch {
    return { kind: "refused" };
  }
}

async function postToken(
  config: Readonly<StravaConfig>,
  fields: Readonly<Record<string, string>>,
  fetchImpl: StravaFetch,
): Promise<StravaTokenResult> {
  const body = new URLSearchParams({
    client_id: config.clientId,
    client_secret: config.clientSecret,
    ...fields,
  });

  try {
    const response = await fetchImpl(
      withTimeout(
        new Request(TOKEN_URL, {
          method: "POST",
          headers: { "content-type": "application/x-www-form-urlencoded" },
          body: body.toString(),
        }),
        TOKEN_TIMEOUT_MS,
      ),
    );

    return await tokenResponse(response);
  } catch {
    // A timeout or transport error leaves the exchange unproven; the code stays unused.
    return { kind: "unknown" };
  }
}

/** Exchanges the callback code in the Worker only; the code never reaches the app or the logs. */
export function exchangeStravaCode(
  config: Readonly<StravaConfig>,
  code: string,
  fetchImpl: StravaFetch = fetch,
): Promise<StravaTokenResult> {
  return postToken(config, { code, grant_type: "authorization_code" }, fetchImpl);
}

/** One refresh with the stored refresh token; Strava rotates it, so the caller must store both. */
export function refreshStravaToken(
  config: Readonly<StravaConfig>,
  refreshToken: string,
  fetchImpl: StravaFetch = fetch,
): Promise<StravaTokenResult> {
  return postToken(config, { grant_type: "refresh_token", refresh_token: refreshToken }, fetchImpl);
}

/**
 * Revokes one token at Strava with the client credentials in Basic auth. Best effort: the local
 * rows are deleted whatever the answer, because keeping a token the user disconnected is worse.
 */
export async function revokeStravaToken(
  config: Readonly<StravaConfig>,
  accessToken: string,
  fetchImpl: StravaFetch = fetch,
): Promise<void> {
  const basic = btoa(config.clientId + ":" + config.clientSecret);

  try {
    await fetchImpl(
      withTimeout(
        new Request(REVOKE_URL, {
          method: "POST",
          headers: {
            authorization: "Basic " + basic,
            "content-type": "application/x-www-form-urlencoded",
          },
          body: new URLSearchParams({ access_token: accessToken }).toString(),
        }),
        TOKEN_TIMEOUT_MS,
      ),
    );
  } catch {
    // Offline or timed out: the local disconnect still removes the tokens.
  }
}

export type StravaPostResult =
  | { readonly kind: "sent"; readonly activityId: string }
  | { readonly kind: "unauthorized" }
  | { readonly kind: "refused" }
  | { readonly kind: "unknown" };

/**
 * The one write: POST /api/v3/activities with the prepared form. The answer is read as sent,
 * unauthorized, refused, or unknown; an unknown result must never be sent again.
 */
export async function postStravaActivity(
  accessToken: string,
  form: Readonly<StravaActivityForm>,
  fetchImpl: StravaFetch = fetch,
): Promise<StravaPostResult> {
  try {
    const response = await fetchImpl(
      withTimeout(
        new Request(ACTIVITIES_URL, {
          method: "POST",
          headers: {
            authorization: "Bearer " + accessToken,
            "content-type": "application/x-www-form-urlencoded",
          },
          body: encodeStravaActivityForm(form),
        }),
        ACTIVITY_TIMEOUT_MS,
      ),
    );

    if (response.status === 401) return { kind: "unauthorized" };

    // A 5xx may have created the activity before failing; it is unknown, never refused.
    if (response.status >= 500) return { kind: "unknown" };

    if (!response.ok) return { kind: "refused" };

    const parsed = stravaActivityResponseSchema.safeParse(await response.json());

    if (!parsed.success) return { kind: "unknown" };

    return {
      kind: "sent",
      activityId: parsed.data.id_str ?? String(parsed.data.id),
    };
  } catch {
    // Timeout, transport error, or a body that stopped mid-answer: the POST may have landed.
    return { kind: "unknown" };
  }
}
