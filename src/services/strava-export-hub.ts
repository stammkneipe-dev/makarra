import { findStravaExport, finishStravaExport } from "../db/strava";
import type { StravaActivityForm } from "../domain/strava-activity-form";
import type { Locale } from "../domain/locale";
import type { StravaExportCreate, StravaExportRow } from "../strava-schemas";
import {
  prepareStravaExport,
  reserveStravaExportFor,
  type StravaExportOutcome,
} from "./strava-export";
import { hubActivity, hubStatus } from "./strava-hub";
import type { StravaHubDeps } from "./strava-hub";

/** One hub write: no token, no retry; the local reservation blocks every duplicate. */
async function sendHub(
  deps: Readonly<StravaHubDeps>,
  subject: string,
  record: Readonly<StravaExportRow>,
  form: Readonly<StravaActivityForm>,
): Promise<StravaExportOutcome> {
  const posted = await hubActivity(deps, subject, record.session_id, form);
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

  if (posted.kind === "reconnect") {
    await finishStravaExport(deps.db, record.id, "failed", null, updatedAt);

    return { kind: "reconnect" };
  }

  if (posted.kind === "unavailable") {
    await finishStravaExport(deps.db, record.id, "failed", null, updatedAt);

    return { kind: "unavailable" };
  }

  await finishStravaExport(deps.db, record.id, "unknown", null, updatedAt);

  return {
    kind: "unknown",
    record: { ...record, status: "unknown", updated_at: updatedAt },
  };
}

/** Sends one session through the shared hub exactly once. */
export async function createHubExport(
  deps: Readonly<StravaHubDeps>,
  subject: string,
  userId: string,
  locale: Locale,
  request: Readonly<StravaExportCreate>,
): Promise<StravaExportOutcome> {
  const prepared = await prepareStravaExport(deps, userId, locale, request);

  if (prepared.kind !== "ready") return prepared;

  // The local row is the duplicate guard; an existing send answers before any hub call.
  const existing = await findStravaExport(deps.db, userId, request.session_id);

  if (existing !== undefined)
    return existing.status === "sent"
      ? { kind: "replay", record: existing }
      : { kind: "blocked", record: existing };

  const status = await hubStatus(deps, subject);

  if (status.kind === "disconnected") return { kind: "not_connected" };

  if (status.kind === "reconnect") return { kind: "reconnect" };

  if (status.kind === "error") return { kind: "unavailable" };

  const reserved = await reserveStravaExportFor(deps, userId, request, prepared.sport);

  if (reserved.kind !== "reserved") return reserved;

  return sendHub(deps, subject, reserved.record, prepared.form);
}
