import { deleteStravaConnection, findStravaConnection, replaceStravaTokens } from "../db/strava";
import { decryptStravaToken, encryptStravaToken } from "../strava-crypto";
import { stravaConfig } from "../strava-config";
import type { StravaConfig, StravaEnv } from "../strava-config";
import { refreshStravaToken, revokeStravaToken } from "./strava";
import type { StravaFetch } from "./strava";

/** Everything the Strava flow touches, injected so a test never reaches the network. */
export type StravaDeps = Readonly<{
  db: Readonly<D1Database>;
  config: StravaConfig;
  fetch: StravaFetch;
  now: () => number;
}>;

/** The request's dependencies, or undefined while the deployment has no Strava client. */
export function stravaDeps(
  env: Readonly<{ DB: Readonly<D1Database> } & StravaEnv>,
  now: () => number = Date.now,
): StravaDeps | undefined {
  const config = stravaConfig(env);

  return config === undefined ? undefined : { db: env.DB, config, fetch, now };
}

/** Sixty seconds of slack: a token that expires on the way is refreshed before the POST. */
const EXPIRY_SLACK_MS = 60_000;

const MAX_REFRESH_ATTEMPTS = 3;

export type StravaTokenAccess =
  | { readonly kind: "ok"; readonly accessToken: string }
  | { readonly kind: "not_connected" }
  | { readonly kind: "reconnect" }
  | { readonly kind: "unknown" };

/**
 * A usable access token, refreshed when it is close to expiry. The compare-and-set on the stored
 * refresh token serializes concurrent refreshes: the loser re-reads the winner's pair.
 */
export function stravaAccessToken(
  deps: Readonly<StravaDeps>,
  userId: string,
  forceRefresh = false,
): Promise<StravaTokenAccess> {
  return refreshAttempt(deps, userId, forceRefresh, 1);
}

async function refreshAttempt(
  deps: Readonly<StravaDeps>,
  userId: string,
  force: boolean,
  attempt: number,
): Promise<StravaTokenAccess> {
  if (attempt > MAX_REFRESH_ATTEMPTS) return { kind: "unknown" };

  const connection = await findStravaConnection(deps.db, userId);

  if (connection === undefined) return { kind: "not_connected" };

  const access = await decryptStravaToken(deps.config, connection.access_token);

  if (access === undefined) return { kind: "reconnect" };

  if (!force && Date.parse(connection.expires_at) > deps.now() + EXPIRY_SLACK_MS)
    return { kind: "ok", accessToken: access };

  const refresh = await decryptStravaToken(deps.config, connection.refresh_token);

  if (refresh === undefined) return { kind: "reconnect" };

  const refreshed = await refreshStravaToken(deps.config, refresh, deps.fetch);

  if (refreshed.kind !== "ok") {
    // Strava rotates the refresh token. A failed refresh after another request won the race
    // leaves the winner's fresh pair stored; retry with it instead of failing this request.
    const latest = await findStravaConnection(deps.db, userId);

    if (latest !== undefined && latest.refresh_token !== connection.refresh_token)
      return refreshAttempt(deps, userId, false, attempt + 1);

    return { kind: "unknown" };
  }

  const stored = await storeRefreshed(deps, userId, connection.refresh_token, refreshed.tokens);

  if (stored) return { kind: "ok", accessToken: refreshed.tokens.access_token };

  // Someone else refreshed first; the next attempt reads their fresh pair.
  return refreshAttempt(deps, userId, false, attempt + 1);
}

type RefreshedPair = Readonly<{
  access_token: string;
  refresh_token: string;
  expires_at: number;
}>;

/** Encrypts and stores the pair; false when another request stored a newer pair first. */
async function storeRefreshed(
  deps: Readonly<StravaDeps>,
  userId: string,
  expectedRefreshToken: string,
  tokens: RefreshedPair,
): Promise<boolean> {
  const [accessToken, refreshToken] = await Promise.all([
    encryptStravaToken(deps.config, tokens.access_token),
    encryptStravaToken(deps.config, tokens.refresh_token),
  ]);

  return replaceStravaTokens(deps.db, userId, expectedRefreshToken, {
    accessToken,
    refreshToken,
    expiresAt: new Date(tokens.expires_at * 1000).toISOString(),
    updatedAt: new Date(deps.now()).toISOString(),
  });
}

/** Account deletion calls this without knowing the flag; absent credentials mean nothing to revoke. */
export function disconnectStravaIfConfigured(
  env: Readonly<{ DB: Readonly<D1Database> } & StravaEnv>,
  userId: string,
): Promise<boolean> {
  const deps = stravaDeps(env);

  return deps === undefined ? Promise.resolve(false) : disconnectStrava(deps, userId);
}

/**
 * Ends the connection: waits in D1 are marked unknown (never sent again), the token is revoked at
 * Strava best effort, and the stored pair and activity ids are deleted. Already sent activities
 * stay at Strava; the export row keeps the session from being sent twice.
 */
export async function disconnectStrava(
  deps: Readonly<StravaDeps>,
  userId: string,
): Promise<boolean> {
  const connection = await findStravaConnection(deps.db, userId);

  if (connection === undefined) return false;

  const access = await decryptStravaToken(deps.config, connection.access_token);

  await deps.db
    .prepare(
      "UPDATE strava_exports SET status = 'unknown', strava_activity_id = NULL, updated_at = ?2" +
        " WHERE user_id = ?1 AND status = 'pending'",
    )
    .bind(userId, new Date(deps.now()).toISOString())
    .run();

  if (access !== undefined) await revokeStravaToken(deps.config, access, deps.fetch);

  await deleteStravaConnection(deps.db, userId);

  return true;
}
