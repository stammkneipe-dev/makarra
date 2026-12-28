import { Hono } from "hono";
import type { Context } from "hono";
import { sessionUser } from "../auth";
import { findSession, listSessions } from "../db/sessions";
import { listStravaExports } from "../db/strava";
import { notFoundPage } from "../dashboard/not-found";
import { stravaExportListPage } from "../dashboard/strava";
import { stravaExportPage } from "../dashboard/strava-export";
import { stravaConnectionFor, stravaIntegrationOff } from "../services/strava-access";
import { stravaExportRecord } from "../services/strava-export";
import { localeMiddleware } from "./training-support";
import type { TrainingEnv } from "./training-support";

type PageContext = Context<TrainingEnv>;

/** The Berlin offset at noon of that day: a proposal the user must confirm, never a fact. */
function berlinOffsetMinutes(performedOn: string): number {
  const noon = new Date(performedOn + "T12:00:00Z");

  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone: "Europe/Berlin",
    timeZoneName: "longOffset",
  }).formatToParts(noon);

  let name = "GMT";

  for (const part of parts) if (part.type === "timeZoneName") name = part.value;

  if (name === "GMT") return 0;

  const match = /^GMT([+-])(\d{2}):(\d{2})$/u.exec(name);

  if (match === null) return 60;

  const sign = match[1] === "-" ? -1 : 1;

  return sign * (Number(match[2]) * 60 + Number(match[3]));
}

/** The export entry: the last sessions and their state. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
async function listPage(c: PageContext): Promise<Response> {
  if (stravaIntegrationOff(c.env)) return c.html(notFoundPage(), 404);

  const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

  if (session === undefined) return c.redirect("/login");

  c.header("Cache-Control", "no-store");

  const locale = c.get("locale");
  const { feature, view } = await stravaConnectionFor(c.env, session.userId);

  if (feature.kind === "off") return c.html(notFoundPage(), 404);

  const [sessions, exports] = await Promise.all([
    listSessions(c.env.DB, session.userId, { limit: 10, include: "swim" }, locale),
    listStravaExports(c.env.DB, session.userId, 100),
  ]);

  return c.html(
    stravaExportListPage(sessions, exports, {
      connected: view.connected,
      connectedAt: view.connected_at,
    }),
  );
}

/** One session: the form with proposed values. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
async function detailPage(c: PageContext): Promise<Response> {
  if (stravaIntegrationOff(c.env)) return c.html(notFoundPage(), 404);

  const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

  if (session === undefined) return c.redirect("/login");

  const locale = c.get("locale");
  const id = c.req.param("id");

  if (id === undefined) return c.html(notFoundPage(), 404);

  const workout = await findSession(c.env.DB, id, session.userId, locale);

  if (workout === undefined) return c.html(notFoundPage(), 404);

  const { feature, view } = await stravaConnectionFor(c.env, session.userId);

  if (feature.kind === "off") return c.html(notFoundPage(), 404);

  const record = await stravaExportRecord(c.env.DB, session.userId, workout.id);

  c.header("Cache-Control", "no-store");

  return c.html(
    stravaExportPage(
      workout,
      undefined,
      {
        startLocal: "",
        offsetMinutes: berlinOffsetMinutes(workout.performed_on),
        elapsedMinutes: workout.type === "strength" ? "" : String(workout.duration_min),
        visibility: "account_default",
      },
      record,
      view.connected,
    ),
  );
}

/** The export entry and one session's page; the POST that runs them is next door. */
export function stravaExportPageRoutes(): Hono<TrainingEnv> {
  const app = new Hono<TrainingEnv>();

  app.use("/strava/export", localeMiddleware);
  app.use("/strava/export/:id", localeMiddleware);

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/strava/export", (c) => listPage(c));
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get("/strava/export/:id", (c) => detailPage(c));

  return app;
}
