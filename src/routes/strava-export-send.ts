import { Hono } from "hono";
import { z } from "zod";
import { sessionUser } from "../auth";
import { findSession } from "../db/sessions";
import { notFoundPage } from "../dashboard/not-found";
import { stravaExportPage, type StravaFormValues } from "../dashboard/strava-export";
import {
  createStravaExportForFeature,
  stravaConnectionViewForFeature,
  stravaFeatureFor,
  stravaIntegrationOff,
  type StravaFeature,
} from "../services/strava-access";
import { stravaExportRecord, stravaPreviewForSession } from "../services/strava-export";
import { stravaVisibilitySchema, type StravaPreviewRequest } from "../strava-schemas";
import { localeMiddleware } from "./training-support";
import type { TrainingEnv } from "./training-support";

type Locale = TrainingEnv["Variables"]["locale"];

const EXPORT_FORM_SCHEMA = z.object({
  action: z.enum(["preview", "send"]),
  start_local: z.string().trim().min(1),
  utc_offset_min: z.coerce.number().int().min(-720).max(840),
  elapsed_min: z.string().trim(),
  visibility: stravaVisibilitySchema,
});

/** Empty means no value yet; a non-positive or non-numeric entry reaches the preview invalid. */
function secondsOf(minutes: string): number | null {
  if (minutes === "") return null;

  const value = Number(minutes);

  return Number.isInteger(value) && value > 0 ? value * 60 : Number.NaN;
}

type ExportForm = Readonly<z.infer<typeof EXPORT_FORM_SCHEMA>>;

function previewRequestOf(workoutId: string, form: ExportForm): StravaPreviewRequest {
  return {
    session_id: workoutId,
    start: { local: form.start_local, utc_offset_s: form.utc_offset_min * 60 },
    elapsed_s: secondsOf(form.elapsed_min),
  };
}

function valuesOf(form: ExportForm): StravaFormValues {
  return {
    startLocal: form.start_local,
    offsetMinutes: form.utc_offset_min,
    elapsedMinutes: form.elapsed_min,
    visibility: form.visibility,
  };
}

/** The POST behind the export page: preview in place, or send once and go to the result. */
export function stravaExportSendRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.use("/strava/export/:id", localeMiddleware);

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/strava/export/:id", async (c) => {
    if (stravaIntegrationOff(c.env)) return c.html(notFoundPage(), 404);

    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined) return c.redirect("/login");

    const feature = await stravaFeatureFor(c.env, session.userId);

    if (feature.kind === "off") return c.html(notFoundPage(), 404);

    const locale = c.get("locale");
    const workout = await findSession(c.env.DB, c.req.param("id"), session.userId, locale);

    if (workout === undefined) return c.html(notFoundPage(), 404);

    const form = EXPORT_FORM_SCHEMA.safeParse(await c.req.parseBody());

    if (!form.success) return c.redirect("/strava/export/" + encodeURIComponent(workout.id));

    if (form.data.action === "preview") {
      const html = await previewHtml(feature, session.userId, locale, workout.id, form.data);

      if (html === undefined) return c.html(notFoundPage(), 404);

      c.header("Cache-Control", "no-store");

      return c.html(html);
    }

    const outcome = await createStravaExportForFeature(feature, session.userId, locale, {
      ...previewRequestOf(workout.id, form.data),
      visibility: form.data.visibility,
    });

    if (outcome.kind === "reconnect") return c.redirect("/strava/connect");

    return c.redirect("/strava/export/" + encodeURIComponent(workout.id));
  });

  return app;
}

/** The page with the preview of the submitted values; nothing is sent. */
async function previewHtml(
  feature: Readonly<StravaFeature>,
  userId: string,
  locale: Locale,
  workoutId: string,
  form: ExportForm,
): Promise<string | undefined> {
  const db = feature.kind === "off" ? undefined : feature.deps.db;

  if (db === undefined) return undefined;

  const workout = await findSession(db, workoutId, userId, locale);

  if (workout === undefined) return undefined;

  const [previewed, view, record] = await Promise.all([
    stravaPreviewForSession(db, userId, locale, previewRequestOf(workoutId, form)),
    stravaConnectionViewForFeature(feature, userId),
    stravaExportRecord(db, userId, workoutId),
  ]);

  return stravaExportPage(
    workout,
    previewed.kind === "ok" ? previewed.preview : undefined,
    valuesOf(form),
    record,
    view.connected,
  );
}
