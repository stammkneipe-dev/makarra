import { Hono } from "hono";
import type { Context } from "hono";
import { errorBody, validationError } from "../http";
import type { ErrorBody } from "../types";
import { stravaExportCreateSchema, stravaPreviewRequestSchema } from "../strava-schemas";
import type { StravaPreview } from "../domain/strava-preview";
import {
  exportRecordView,
  stravaExportRecord,
  stravaPreviewForSession,
} from "../services/strava-export";
import type { StravaExportOutcome } from "../services/strava-export";
import {
  createStravaExportForFeature,
  disconnectStravaForFeature,
  stravaConnectionFor,
  stravaFeatureFor,
} from "../services/strava-access";
import { zodIssues } from "../schemas";
import { notFound } from "./training-support";
import type { Clock, TrainingEnv } from "./training-support";

type ApiContext = Context<TrainingEnv>;

/** A conflict with the reason an app branches on; never a new error code. */
function conflict(reason: string, message: string): ErrorBody {
  return { error: { code: "conflict", message, details: { reason } } };
}

/** The one upstream failure shape: internal, with the reason that says whether a resend is safe. */
function upstream(reason: string, message: string): ErrorBody {
  return { error: { code: "internal", message, details: { reason } } };
}

function previewIssues(preview: Readonly<StravaPreview>): { path: string; message: string }[] {
  if (preview.status === "incomplete")
    return preview.missing.map((field) => ({ path: field, message: "missing" }));

  if (preview.status === "invalid")
    return preview.issues.map((issue) => ({ path: issue.field, message: issue.problem }));

  return [];
}

/** Maps the one send outcome to status and body; a replay says so in a header. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
function exportResponse(c: ApiContext, outcome: Readonly<StravaExportOutcome>): Response {
  switch (outcome.kind) {
    case "not_found":
      return c.json(notFound("session"), 404);
    case "not_connected":
      return c.json(conflict("strava_not_connected", "Connect Strava first."), 409);
    case "reconnect":
      return c.json(conflict("strava_reconnect", "Reconnect Strava."), 409);
    case "invalid":
      return c.json(
        validationError("The export is not ready.", previewIssues(outcome.preview)),
        400,
      );
    case "replay":
      c.header("X-Idempotent-Replay", "true");

      return c.json({ export: exportRecordView(outcome.record) }, 200);
    case "blocked":
      return c.json(
        conflict(
          "strava_export_" + outcome.record.status,
          "This session already has an export. Check Strava before sending again.",
        ),
        409,
      );
    case "sent":
      return c.json({ export: exportRecordView(outcome.record) }, 201);
    case "refused":
      return c.json(
        upstream("strava_refused", "Strava refused the activity. It was not sent again."),
        502,
      );
    case "unknown":
      return c.json(upstream("strava_result_unknown", "The result is unclear. Check Strava."), 502);
    case "unavailable":
      return c.json(upstream("strava_unavailable", "Strava did not answer. Try again later."), 502);
    default:
      return c.json(upstream("strava_unexpected", "Unexpected answer."), 502);
  }
}

/** Connection state; always 200 so an app can hide the feature when it is off. */
function connectionRoute(clock: Clock) {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  return async (c: ApiContext): Promise<Response> => {
    const { view } = await stravaConnectionFor(c.env, c.get("userId"), clock);

    c.header("Cache-Control", "no-store");

    return c.json(view);
  };
}

/** Local preview only; no token, no network. */
function previewRoute(clock: Clock) {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  return async (c: ApiContext): Promise<Response> => {
    const feature = await stravaFeatureFor(c.env, c.get("userId"), clock);

    if (feature.kind === "off") return c.json(notFound("strava"), 404);

    const body = stravaPreviewRequestSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid Strava preview.", zodIssues(body.error.issues)), 400);

    const previewed = await stravaPreviewForSession(
      c.env.DB,
      c.get("userId"),
      c.get("locale"),
      body.data,
    );

    if (previewed.kind === "not_found") return c.json(notFound("session"), 404);

    c.header("Cache-Control", "no-store");

    return c.json({ preview: previewed.preview });
  };
}

/** The one write; the reservation inside makes a second call answer instead of sending. */
function createExportRoute(clock: Clock) {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  return async (c: ApiContext): Promise<Response> => {
    const feature = await stravaFeatureFor(c.env, c.get("userId"), clock);

    if (feature.kind === "off") return c.json(notFound("strava"), 404);

    const body = stravaExportCreateSchema.safeParse(await c.req.json().catch(() => {}));

    if (!body.success)
      return c.json(validationError("Invalid Strava export.", zodIssues(body.error.issues)), 400);

    const outcome = await createStravaExportForFeature(
      feature,
      c.get("userId"),
      c.get("locale"),
      body.data,
    );

    c.header("Cache-Control", "no-store");

    return exportResponse(c, outcome);
  };
}

/** The stored state of one session's export. */
function exportRecordRoute(clock: Clock) {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  return async (c: ApiContext): Promise<Response> => {
    const feature = await stravaFeatureFor(c.env, c.get("userId"), clock);

    if (feature.kind === "off") return c.json(notFound("strava"), 404);

    const sessionId = c.req.param("sessionId");

    if (sessionId === undefined) return c.json(notFound("strava export"), 404);

    const record = await stravaExportRecord(c.env.DB, c.get("userId"), sessionId);

    return record === undefined
      ? c.json(notFound("strava export"), 404)
      : c.json({ export: record });
  };
}

/** Disconnect: hub clears the grant, legacy revokes and deletes tokens; both settle waits. */
function disconnectRoute(clock: Clock) {
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  return async (c: ApiContext): Promise<Response> => {
    const feature = await stravaFeatureFor(c.env, c.get("userId"), clock);

    if (feature.kind === "off") return c.json(notFound("strava"), 404);

    const disconnected = await disconnectStravaForFeature(feature, c.get("userId"));

    if (disconnected) return c.json({ disconnected: true });

    return feature.kind === "hub"
      ? c.json(upstream("strava_unavailable", "Strava did not answer. Try again later."), 502)
      : c.json(errorBody("not_found", "No Strava connection."), 404);
  };
}

/** The Strava routes of the bearer API; the feature flag answers 404 on everything but status. */
export function stravaApiRoutes(clock: Clock): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.get("/api/strava/connection", connectionRoute(clock));
  app.post("/api/strava/preview", previewRoute(clock));
  app.post("/api/strava/exports", createExportRoute(clock));
  app.get("/api/strava/exports/:sessionId", exportRecordRoute(clock));
  app.delete("/api/strava/connection", disconnectRoute(clock));

  return app;
}
