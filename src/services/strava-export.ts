import { exerciseKinds } from "../db/exercises";
import {
  findStravaConnection,
  findStravaExport,
  finishStravaExport,
  reserveStravaExport,
} from "../db/strava";
import { findSession } from "../db/sessions";
import type { Locale } from "../domain/locale";
import { prepareStravaActivityRequest } from "../domain/strava-activity-form";
import { stravaWorkoutText } from "./strava-workout-text";
import type { StravaActivityForm, StravaVisibility } from "../domain/strava-activity-form";
import { previewStravaExport } from "../domain/strava-preview";
import type { StravaPreview, StravaSport } from "../domain/strava-preview";
import type { StravaExportCreate, StravaPreviewRequest } from "../strava-schemas";
import type { StravaExportRow } from "../strava-schemas";
import { postStravaActivity } from "./strava";
import { stravaAccessToken } from "./strava-tokens";
import type { StravaDeps, StravaTokenAccess } from "./strava-tokens";

export type StravaConnectionView = Readonly<{
  enabled: boolean;
  connected: boolean;
  connected_at: string | null;
  scope: string | null;
}>;

/** What the user and the apps may know about the connection; never a token or athlete id. */
export async function stravaConnectionView(
  db: Readonly<D1Database>,
  userId: string,
  enabled: boolean,
): Promise<StravaConnectionView> {
  const connection = enabled ? await findStravaConnection(db, userId) : undefined;

  return {
    enabled,
    connected: connection !== undefined,
    connected_at: connection?.connected_at ?? null,
    scope: connection?.scope ?? null,
  };
}

export type StravaPreviewOutcome =
  | { readonly kind: "not_found" }
  | { readonly kind: "ok"; readonly preview: StravaPreview };

/** The local preview of one own session; another user's id reads as not found. */
export async function stravaPreviewForSession(
  db: Readonly<D1Database>,
  userId: string,
  locale: Locale,
  request: Readonly<StravaPreviewRequest>,
): Promise<StravaPreviewOutcome> {
  const session = await findSession(db, request.session_id, userId, locale);

  if (session === undefined) return { kind: "not_found" };

  const includeSets = request.include_sets === true;
  const exerciseIds: string[] = [];

  if (includeSets && session.type === "strength")
    for (const entry of session.exercises) exerciseIds.push(entry.exercise_id);

  const catalog = includeSets ? await exerciseKinds(db, userId, exerciseIds) : {};

  return {
    kind: "ok",
    preview: previewStravaExport({
      source: session,
      start: request.start,
      elapsed_s: request.elapsed_s,
      set_preview: includeSets ? { catalog } : null,
    }),
  };
}

export type StravaExportOutcome =
  | { readonly kind: "not_connected" }
  | { readonly kind: "reconnect" }
  | { readonly kind: "not_found" }
  | { readonly kind: "invalid"; readonly preview: StravaPreview }
  | { readonly kind: "replay"; readonly record: StravaExportRow }
  | { readonly kind: "blocked"; readonly record: StravaExportRow }
  | { readonly kind: "sent"; readonly record: StravaExportRow }
  | { readonly kind: "refused"; readonly record: StravaExportRow }
  | { readonly kind: "unknown"; readonly record: StravaExportRow }
  | { readonly kind: "unavailable" };

/** The export row without its owner; what the API returns. */
export type StravaExportRecord = Readonly<{
  id: string;
  session_id: string;
  sport_type: string;
  visibility: StravaVisibility;
  status: StravaExportRow["status"];
  strava_activity_id: string | null;
  created_at: string;
  updated_at: string;
}>;

/** The API's view of one session's export, without the owner id. */
export async function stravaExportRecord(
  db: Readonly<D1Database>,
  userId: string,
  sessionId: string,
): Promise<StravaExportRecord | undefined> {
  const record = await findStravaExport(db, userId, sessionId);

  return record === undefined ? undefined : exportRecordView(record);
}

export function exportRecordView(record: Readonly<StravaExportRow>): StravaExportRecord {
  return {
    id: record.id,
    session_id: record.session_id,
    sport_type: record.sport_type,
    visibility: record.visibility,
    status: record.status,
    strava_activity_id: record.strava_activity_id,
    created_at: record.created_at,
    updated_at: record.updated_at,
  };
}

export type PreparedStravaExport =
  | { readonly kind: "not_found" }
  | { readonly kind: "invalid"; readonly preview: StravaPreview }
  | {
      readonly kind: "ready";
      readonly form: StravaActivityForm;
      readonly sport: StravaSport;
    };

export type StravaStore = Readonly<{ db: Readonly<D1Database>; now: () => number }>;

/** Rebuilds the form from stored data; the client's summary is never trusted. */
export async function prepareStravaExport(
  store: Readonly<StravaStore>,
  userId: string,
  locale: Locale,
  request: Readonly<StravaExportCreate>,
): Promise<PreparedStravaExport> {
  const previewed = await stravaPreviewForSession(store.db, userId, locale, {
    session_id: request.session_id,
    start: request.start,
    elapsed_s: request.elapsed_s,
  });

  if (previewed.kind === "not_found") return { kind: "not_found" };

  if (previewed.preview.status !== "ready") return { kind: "invalid", preview: previewed.preview };

  const session = await findSession(store.db, request.session_id, userId, locale);

  const prepared = prepareStravaActivityRequest({
    preview: previewed.preview,
    confirmed: true,
    visibility: request.visibility,
    description:
      session?.type === "strength"
        ? await stravaWorkoutText(store.db, userId, locale, session.exercises)
        : null,
  });

  return prepared.status === "ready"
    ? { kind: "ready", form: prepared.form, sport: previewed.preview.summary.sport }
    : { kind: "invalid", preview: previewed.preview };
}

export type ReservedStravaExport =
  | { readonly kind: "reserved"; readonly record: StravaExportRow }
  | { readonly kind: "replay"; readonly record: StravaExportRow }
  | { readonly kind: "blocked"; readonly record: StravaExportRow }
  | { readonly kind: "not_found" };

/** One row per owner and session: the reservation is the only right to send. */
export async function reserveStravaExportFor(
  store: Readonly<StravaStore>,
  userId: string,
  request: Readonly<StravaExportCreate>,
  sport: StravaSport,
): Promise<ReservedStravaExport> {
  const nowIso = new Date(store.now()).toISOString();

  const reserved = await reserveStravaExport(store.db, {
    id: crypto.randomUUID(),
    userId,
    sessionId: request.session_id,
    sportType: sport,
    visibility: request.visibility,
    createdAt: nowIso,
  });

  if (reserved === "reserved") {
    const record = await findStravaExport(store.db, userId, request.session_id);

    return record === undefined ? { kind: "not_found" } : { kind: "reserved", record };
  }

  const existing = await findStravaExport(store.db, userId, request.session_id);

  // The session was deleted between reserve and read; its cascade took the reservation.
  if (existing === undefined) return { kind: "not_found" };

  return existing.status === "sent"
    ? { kind: "replay", record: existing }
    : { kind: "blocked", record: existing };
}

function tokenOutcome(kind: StravaTokenAccess["kind"]): StravaExportOutcome {
  if (kind === "not_connected" || kind === "reconnect") return { kind };

  return { kind: "unavailable" };
}

/** Sends the reserved form once and records exactly one final state. */
async function send(
  deps: Readonly<StravaDeps>,
  userId: string,
  record: Readonly<StravaExportRow>,
  form: Readonly<StravaActivityForm>,
  accessToken: string,
): Promise<StravaExportOutcome> {
  let posted = await postStravaActivity(accessToken, form, deps.fetch);

  // A 401 created nothing; one forced refresh and one retry are safe. Any other answer is final.
  if (posted.kind === "unauthorized") {
    const refreshed = await stravaAccessToken(deps, userId, true);

    if (refreshed.kind === "ok")
      posted = await postStravaActivity(refreshed.accessToken, form, deps.fetch);
    else return tokenOutcome(refreshed.kind);
  }

  const updatedAt = new Date(deps.now()).toISOString();

  if (posted.kind === "sent") {
    await finishStravaExport(deps.db, record.id, "sent", posted.activityId, updatedAt);

    return {
      kind: "sent",
      record: {
        ...record,
        status: "sent",
        strava_activity_id: posted.activityId,
        updated_at: updatedAt,
      },
    };
  }

  if (posted.kind === "refused") {
    await finishStravaExport(deps.db, record.id, "failed", null, updatedAt);

    return { kind: "refused", record: { ...record, status: "failed", updated_at: updatedAt } };
  }

  if (posted.kind === "unauthorized") {
    await finishStravaExport(deps.db, record.id, "failed", null, updatedAt);

    return { kind: "reconnect" };
  }

  await finishStravaExport(deps.db, record.id, "unknown", null, updatedAt);

  return { kind: "unknown", record: { ...record, status: "unknown", updated_at: updatedAt } };
}

/**
 * Sends one session once. The reservation is written before the POST; an existing reservation
 * answers instead of sending again, whatever its state. Only activity:write data leaves.
 */
export async function createStravaExport(
  deps: Readonly<StravaDeps>,
  userId: string,
  locale: Locale,
  request: Readonly<StravaExportCreate>,
): Promise<StravaExportOutcome> {
  const prepared = await prepareStravaExport(deps, userId, locale, request);

  if (prepared.kind !== "ready") return prepared;

  const tokens = await stravaAccessToken(deps, userId);

  if (tokens.kind !== "ok") return tokenOutcome(tokens.kind);

  const reserved = await reserveStravaExportFor(deps, userId, request, prepared.sport);

  if (reserved.kind !== "reserved") return reserved;

  return send(deps, userId, reserved.record, prepared.form, tokens.accessToken);
}
