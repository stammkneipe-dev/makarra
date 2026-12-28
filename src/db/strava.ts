import {
  stravaConnectionRowSchema,
  stravaExportRowSchema,
  stravaExportStatusSchema,
  stravaTransactionRowSchema,
} from "../strava-schemas";
import type {
  StravaConnectionRow,
  StravaExportRow,
  StravaExportStatus,
  StravaTransactionRow,
  StravaVisibilityChoice,
} from "../strava-schemas";

/** A new connection after the code exchange; tokens are already encrypted. */
export type NewStravaConnection = Readonly<{
  userId: string;
  athleteId: number;
  scope: string;
  accessToken: string;
  refreshToken: string;
  expiresAt: string;
  connectedAt: string;
}>;

/** The token pair a refresh produced, with the ciphertext it replaces for the compare-and-set. */
export type RefreshedStravaTokens = Readonly<{
  accessToken: string;
  refreshToken: string;
  expiresAt: string;
  updatedAt: string;
}>;

export async function findStravaConnection(
  db: Readonly<D1Database>,
  userId: string,
): Promise<StravaConnectionRow | undefined> {
  const raw = await db
    .prepare(
      "SELECT user_id, athlete_id, scope, access_token, refresh_token, expires_at, connected_at, updated_at" +
        " FROM strava_connections WHERE user_id = ?1",
    )
    .bind(userId)
    .first();

  return raw === null ? undefined : stravaConnectionRowSchema.parse(raw);
}

/** One connection per user: a fresh authorization replaces the old tokens and athlete. */
export async function saveStravaConnection(
  db: Readonly<D1Database>,
  connection: Readonly<NewStravaConnection>,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO strava_connections" +
        " (user_id, athlete_id, scope, access_token, refresh_token, expires_at, connected_at, updated_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?7)" +
        " ON CONFLICT (user_id) DO UPDATE SET athlete_id = excluded.athlete_id," +
        " scope = excluded.scope, access_token = excluded.access_token," +
        " refresh_token = excluded.refresh_token, expires_at = excluded.expires_at," +
        " connected_at = excluded.connected_at, updated_at = excluded.updated_at",
    )
    .bind(
      connection.userId,
      connection.athleteId,
      connection.scope,
      connection.accessToken,
      connection.refreshToken,
      connection.expiresAt,
      connection.connectedAt,
    )
    .run();
}

/**
 * Writes a refreshed pair only if the stored refresh token is still the one the caller read.
 * A concurrent refresh wins first; the loser re-reads instead of overwriting the winner.
 */
export async function replaceStravaTokens(
  db: Readonly<D1Database>,
  userId: string,
  expectedRefreshToken: string,
  tokens: Readonly<RefreshedStravaTokens>,
): Promise<boolean> {
  const updated = await db
    .prepare(
      "UPDATE strava_connections SET access_token = ?3, refresh_token = ?4," +
        " expires_at = ?5, updated_at = ?6 WHERE user_id = ?1 AND refresh_token = ?2",
    )
    .bind(
      userId,
      expectedRefreshToken,
      tokens.accessToken,
      tokens.refreshToken,
      tokens.expiresAt,
      tokens.updatedAt,
    )
    .run();

  return updated.meta.changes === 1;
}

/** Waiting sends become unknown after a disconnect; they are never sent again. */
export async function markPendingStravaExportsUnknown(
  db: Readonly<D1Database>,
  userId: string,
  updatedAt: string,
): Promise<void> {
  await db
    .prepare(
      "UPDATE strava_exports SET status = 'unknown', strava_activity_id = NULL, updated_at = ?2" +
        " WHERE user_id = ?1 AND status = 'pending'",
    )
    .bind(userId, updatedAt)
    .run();
}

export async function deleteStravaConnection(
  db: Readonly<D1Database>,
  userId: string,
): Promise<boolean> {
  const deleted = await db
    .prepare("DELETE FROM strava_connections WHERE user_id = ?1")
    .bind(userId)
    .run();

  return deleted.meta.changes > 0;
}

export async function insertStravaTransaction(
  db: Readonly<D1Database>,
  transaction: Readonly<{
    stateHash: string;
    userId: string;
    client: "web" | "ios" | "android";
    createdAt: string;
    expiresAt: string;
  }>,
): Promise<void> {
  await db
    .prepare(
      "INSERT INTO strava_oauth_transactions (state_hash, user_id, client, created_at, expires_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5)",
    )
    .bind(
      transaction.stateHash,
      transaction.userId,
      transaction.client,
      transaction.createdAt,
      transaction.expiresAt,
    )
    .run();
}

/** Claims the state once; a replayed, expired or unknown state changes no row. */
export async function takeStravaTransaction(
  db: Readonly<D1Database>,
  stateHash: string,
  nowIso: string,
): Promise<StravaTransactionRow | undefined> {
  const claimed = await db
    .prepare(
      "UPDATE strava_oauth_transactions SET consumed_at = ?2" +
        " WHERE state_hash = ?1 AND consumed_at IS NULL AND expires_at > ?2",
    )
    .bind(stateHash, nowIso)
    .run();

  if (claimed.meta.changes !== 1) return undefined;

  const raw = await db
    .prepare("SELECT user_id, client FROM strava_oauth_transactions WHERE state_hash = ?1")
    .bind(stateHash)
    .first();

  return raw === null ? undefined : stravaTransactionRowSchema.parse(raw);
}

/** Bounded sweep of old states; the callback stays cheap. */
export async function deleteExpiredStravaTransactions(
  db: Readonly<D1Database>,
  nowIso: string,
): Promise<void> {
  await db
    .prepare(
      "DELETE FROM strava_oauth_transactions WHERE state_hash IN" +
        " (SELECT state_hash FROM strava_oauth_transactions WHERE expires_at <= ?1 LIMIT 100)",
    )
    .bind(nowIso)
    .run();
}

export type NewStravaExport = Readonly<{
  id: string;
  userId: string;
  sessionId: string;
  sportType: string;
  visibility: StravaVisibilityChoice;
  createdAt: string;
}>;

/**
 * Reserves the one send of a session before the POST. A second caller, from either device or
 * after a reconnect, inserts no row and must read the existing state instead of sending.
 */
export async function reserveStravaExport(
  db: Readonly<D1Database>,
  record: Readonly<NewStravaExport>,
): Promise<"reserved" | "exists"> {
  const inserted = await db
    .prepare(
      "INSERT INTO strava_exports" +
        " (id, user_id, session_id, sport_type, visibility, status, strava_activity_id, created_at, updated_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, 'pending', NULL, ?6, ?6)" +
        " ON CONFLICT (user_id, session_id) DO NOTHING",
    )
    .bind(
      record.id,
      record.userId,
      record.sessionId,
      record.sportType,
      record.visibility,
      record.createdAt,
    )
    .run();

  return inserted.meta.changes === 1 ? "reserved" : "exists";
}

export async function findStravaExport(
  db: Readonly<D1Database>,
  userId: string,
  sessionId: string,
): Promise<StravaExportRow | undefined> {
  const raw = await db
    .prepare(
      "SELECT id, user_id, session_id, sport_type, visibility, status, strava_activity_id, created_at, updated_at" +
        " FROM strava_exports WHERE user_id = ?1 AND session_id = ?2",
    )
    .bind(userId, sessionId)
    .first();

  return raw === null ? undefined : stravaExportRowSchema.parse(raw);
}

/** Newest first; the dashboard and the app read the same small list. */
export async function listStravaExports(
  db: Readonly<D1Database>,
  userId: string,
  limit: number,
): Promise<StravaExportRow[]> {
  const result = await db
    .prepare(
      "SELECT id, user_id, session_id, sport_type, visibility, status, strava_activity_id, created_at, updated_at" +
        " FROM strava_exports WHERE user_id = ?1 ORDER BY created_at DESC LIMIT ?2",
    )
    .bind(userId, limit)
    .all();

  const rows: StravaExportRow[] = [];

  for (const raw of result.results) rows.push(stravaExportRowSchema.parse(raw));

  return rows;
}

/**
 * Moves a pending reservation to its final state. Only pending changes: a late answer after
 * another request already recorded the outcome can never overwrite it.
 */
export async function finishStravaExport(
  db: Readonly<D1Database>,
  id: string,
  status: Readonly<Exclude<StravaExportStatus, "pending">>,
  stravaActivityId: string | null,
  updatedAt: string,
): Promise<boolean> {
  const updated = await db
    .prepare(
      "UPDATE strava_exports SET status = ?2, strava_activity_id = ?3, updated_at = ?4" +
        " WHERE id = ?1 AND status = 'pending'",
    )
    .bind(id, stravaExportStatusSchema.parse(status), stravaActivityId, updatedAt)
    .run();

  return updated.meta.changes === 1;
}
