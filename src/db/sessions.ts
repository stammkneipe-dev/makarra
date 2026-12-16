import type { z } from "zod";
import type { Locale } from "../domain/locale";
import { trainingSessionRowSchema } from "../schemas";
import type { BikeSession, Session, SessionExercise, SwimSession } from "../types";
import type { NewEntry } from "./session-entries";
import { entryStatements, loadEntries } from "./session-entries";
import type { OrderedEntry } from "./session-order";
import { reorderStatements } from "./session-order";

export interface SessionFilter {
  readonly limit: number;
  readonly type?: "strength" | "bike" | "swim" | undefined;
  readonly before?: string | undefined;
  /** A list without type leaves swim sessions out unless include is "swim" (ADR-017). */
  readonly include?: "swim" | undefined;
}

export interface NewSessionBase {
  readonly id: string;
  readonly userId: string;
  readonly clientRequestId: string | null;
  readonly performedOn: string;
  readonly notes: string | null;
  readonly nowIso: string;
}

export type NewSession =
  | (NewSessionBase & { readonly type: "strength"; readonly exercises: readonly NewEntry[] })
  | (NewSessionBase & {
      readonly type: "bike";
      readonly durationMin: number;
      readonly distanceKm: number | null;
      readonly kcal: number | null;
    })
  | (NewSessionBase & {
      readonly type: "swim";
      readonly durationMin: number;
      readonly distanceM: number | null;
      readonly poolLengthM: number | null;
      readonly kcal: number | null;
    });

/** The stored metadata a patch starts from; fields of another type are null. */
export interface SessionMetadata {
  readonly id: string;
  readonly performed_on: string;
  readonly notes: string | null;
  readonly duration_min: number | null;
  readonly distance_km: number | null;
  readonly distance_m: number | null;
  readonly pool_length_m: number | null;
  readonly kcal: number | null;
}

export type SessionChanges = Readonly<{
  performed_on?: string | undefined;
  notes?: string | null | undefined;
  duration_min?: number | undefined;
  distance_km?: number | null | undefined;
  distance_m?: number | null | undefined;
  pool_length_m?: number | null | undefined;
  kcal?: number | null | undefined;
}>;

const SESSION_SELECT =
  "SELECT id, client_request_id, performed_on, type, notes, duration_min, distance_km, kcal," +
  " distance_m, pool_length_m, created_at, updated_at FROM sessions_data";

type TrainingSessionRow = z.infer<typeof trainingSessionRowSchema>;

async function toSessions(
  db: Readonly<D1Database>,
  parsed: readonly Readonly<TrainingSessionRow>[],
  locale: Locale,
): Promise<Session[]> {
  const strengthIds = parsed.flatMap((row) => (row.type === "strength" ? [row.id] : []));

  const entries =
    strengthIds.length === 0
      ? new Map<string, SessionExercise[]>()
      : await loadEntries(db, strengthIds, locale);

  return parsed.map((row) => {
    const base = {
      id: row.id,
      client_request_id: row.client_request_id,
      performed_on: row.performed_on,
      notes: row.notes,
      created_at: row.created_at,
      updated_at: row.updated_at,
    };

    if (row.type === "strength")
      return { ...base, type: "strength", exercises: entries.get(row.id) ?? [] };

    if (row.type === "swim") {
      const swim: SwimSession = {
        ...base,
        type: "swim",
        duration_min: row.duration_min,
        distance_m: row.distance_m,
        pool_length_m: row.pool_length_m,
        kcal: row.kcal,
      };

      return swim;
    }

    const bike: BikeSession = {
      ...base,
      type: "bike",
      duration_min: row.duration_min,
      distance_km: row.distance_km,
      kcal: row.kcal,
    };

    return bike;
  });
}

/** Newest performed_on first; `before` is exclusive. A swim needs type or include (ADR-017). */
export async function listSessions(
  db: Readonly<D1Database>,
  userId: string,
  filter: SessionFilter,
  locale: Locale,
): Promise<Session[]> {
  const result = await db
    .prepare(
      SESSION_SELECT +
        " WHERE user_id = ?1 AND (?2 IS NULL OR type = ?2) AND (?3 IS NULL OR performed_on < ?3)" +
        " AND (?2 IS NOT NULL OR ?5 IS NOT NULL OR type <> 'swim')" +
        " ORDER BY performed_on DESC, created_at DESC, id LIMIT ?4",
    )
    .bind(userId, filter.type ?? null, filter.before ?? null, filter.limit, filter.include ?? null)
    .all();

  const rows: TrainingSessionRow[] = [];

  for (const raw of result.results) rows.push(trainingSessionRowSchema.parse(raw));

  return toSessions(db, rows, locale);
}

/** Every session of the user, oldest performed_on first. */
export async function allSessions(
  db: Readonly<D1Database>,
  userId: string,
  locale: Locale,
): Promise<Session[]> {
  const result = await db
    .prepare(SESSION_SELECT + " WHERE user_id = ?1 ORDER BY performed_on, created_at, id")
    .bind(userId)
    .all();

  const rows: TrainingSessionRow[] = [];

  for (const raw of result.results) rows.push(trainingSessionRowSchema.parse(raw));

  return toSessions(db, rows, locale);
}

export async function findSession(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  locale: Locale,
): Promise<Session | undefined> {
  const raw = await db
    .prepare(SESSION_SELECT + " WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .first();

  if (raw === null) return undefined;

  const [session] = await toSessions(db, [trainingSessionRowSchema.parse(raw)], locale);

  return session;
}

export async function findSessionByRequest(
  db: Readonly<D1Database>,
  clientRequestId: string,
  userId: string,
  locale: Locale,
): Promise<Session | undefined> {
  const raw = await db
    .prepare(SESSION_SELECT + " WHERE client_request_id = ?1 AND user_id = ?2")
    .bind(clientRequestId, userId)
    .first();

  if (raw === null) return undefined;

  const [session] = await toSessions(db, [trainingSessionRowSchema.parse(raw)], locale);

  return session;
}

/**
 * The session, its entries, and its sets as statements, so a caller can append its own to the
 * same batch (the import's idempotency row, ADR-034).
 */
export function sessionStatements(
  db: Readonly<D1Database>,
  session: NewSession,
): D1PreparedStatement[] {
  const insert = db
    .prepare(
      "INSERT INTO sessions_data (id, user_id, client_request_id, performed_on, type, notes," +
        " duration_min, distance_km, kcal, distance_m, pool_length_m, created_at, updated_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?12)",
    )
    .bind(
      session.id,
      session.userId,
      session.clientRequestId,
      session.performedOn,
      session.type,
      session.notes,
      session.type === "strength" ? null : session.durationMin,
      session.type === "bike" ? session.distanceKm : null,
      session.type === "strength" ? null : session.kcal,
      session.type === "swim" ? session.distanceM : null,
      session.type === "swim" ? session.poolLengthM : null,
      session.nowIso,
    );

  const entries =
    session.type === "strength" ? entryStatements(db, session.id, session.exercises) : [];

  return [insert, ...entries];
}

/** One batch, so the session, its entries, and its sets land together or not at all. */
export async function insertSession(db: Readonly<D1Database>, session: NewSession): Promise<void> {
  await db.batch(sessionStatements(db, session));
}

/** Omitted fields keep their value. A new entry order (issue #92) lands in the same batch. */
export async function updateSession(
  db: Readonly<D1Database>,
  session: SessionMetadata,
  userId: string,
  changes: SessionChanges,
  nowIso: string,
  order: readonly OrderedEntry[] = [],
): Promise<void> {
  const update = db
    .prepare(
      "UPDATE sessions_data SET performed_on = ?3, notes = ?4, duration_min = ?5," +
        " distance_km = ?6, kcal = ?7, updated_at = ?8, distance_m = ?9, pool_length_m = ?10" +
        " WHERE id = ?1 AND user_id = ?2",
    )
    .bind(
      session.id,
      userId,
      changes.performed_on ?? session.performed_on,
      changes.notes === undefined ? session.notes : changes.notes,
      changes.duration_min ?? session.duration_min,
      changes.distance_km === undefined ? session.distance_km : changes.distance_km,
      changes.kcal === undefined ? session.kcal : changes.kcal,
      nowIso,
      changes.distance_m === undefined ? session.distance_m : changes.distance_m,
      changes.pool_length_m === undefined ? session.pool_length_m : changes.pool_length_m,
    );

  const reorder = order.length === 0 ? [] : reorderStatements(db, session.id, order);

  await db.batch([...reorder, update]);
}

export async function deleteSession(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<void> {
  await db
    .prepare("DELETE FROM sessions_data WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .run();
}
