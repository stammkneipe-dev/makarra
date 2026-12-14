import { Hono } from "hono";
import { pendingRequests, withdrawRequest } from "../db/share-requests";
import { createRequest, decideRequest, previewRequest } from "../share-requests";
import {
  requestSchema,
  shareCodeSchema,
  requestFormSchema as formSchema,
  requestIdSchema,
} from "../share-schemas";
import { identityGate } from "../identity-gate";
import { errorBody, unavailableBody, validationError, htmlResponse } from "../http";
import { zodIssues } from "../schemas";
import { shareGonePage, shareUnavailablePage } from "../dashboard/share-accept";
import { decisionPage, linkPage } from "../dashboard/trainer";
import type { TrainingEnv } from "./training-support";

export const ROOT = "/api/shares/requests";
const GONE = errorBody("not_found", "No such invitation, or it was used or expired.");

export function requestRoutes() {
  const app = new Hono<TrainingEnv>();

  app.route("/", creationRoutes());
  app.route("/", decisionRoutes());

  return app;
}

function creationRoutes() {
  const app = new Hono<TrainingEnv>();

  for (const path of [ROOT, "/trainer/requests"]) {
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
    app.post(path, async (c) => {
      const web = path !== ROOT;
      const form = web ? formSchema.safeParse(await c.req.parseBody({ all: true })) : undefined;

      const body = requestSchema.safeParse(
        web ? { resources: form?.data?.resources } : await c.req.json().catch(() => {}),
      );

      if (!body.success)
        return web
          ? htmlResponse(decisionPage("Bitte mindestens einen Bereich auswählen."), 400)
          : c.json(validationError("Invalid request.", zodIssues(body.error.issues)), 400);
      const viewer = c.get("userId");
      const limit = await c.env.OAUTH_REGISTER_LIMIT.limit({ key: "trainer:" + viewer });

      if (!limit.success)
        return web
          ? htmlResponse(decisionPage("Bitte warte eine Minute."), 429)
          : c.json(errorBody("internal", "Too many requests."), 429);

      const link = await createRequest(
        c.env.DB,
        viewer,
        body.data.resources,
        new URL(c.req.url).origin,
      );

      return web ? htmlResponse(linkPage(link.url)) : c.json(link, 201);
    });
  }

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get(ROOT, async (c) => c.json(await pendingRequests(c.env.DB, c.get("userId"))));
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.get(ROOT + "/:code", async (c) => {
    const code = shareCodeSchema.safeParse(c.req.param("code"));

    if (!code.success) return c.json(GONE, 404);
    const result = await previewRequest(c.env.DB, code.data, c.get("userId"));

    return result === null ? c.json(GONE, 404) : c.json(result);
  });

  return app;
}

function decisionRoutes() {
  const app = new Hono<TrainingEnv>();

  for (const action of ["accept", "decline"] as const) {
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
    app.post(ROOT + "/:code/" + action, async (c) => {
      const code = shareCodeSchema.safeParse(c.req.param("code"));

      if (!code.success) return c.json(GONE, 404);

      const body =
        action === "accept"
          ? requestSchema.safeParse(await c.req.json().catch(() => {}))
          : undefined;

      if (body !== undefined && !body.success)
        return c.json(validationError("Invalid selection.", zodIssues(body.error.issues)), 400);

      const result = await decideRequest(
        c.env.DB,
        identityGate(c.env),
        c.get("userId"),
        code.data,
        body?.data.resources ?? "decline",
      );

      if (result === "gone") return c.json(GONE, 404);

      return result === "unavailable" || result === "incomplete"
        ? c.json(unavailableBody(), 503)
        : c.body(null, 204);
    });
  }

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.delete(ROOT + "/pending/:id", async (c) => {
    const id = requestIdSchema.safeParse(c.req.param("id"));

    return id.success && (await withdrawRequest(c.env.DB, c.get("userId"), id.data))
      ? c.body(null, 204)
      : c.json(GONE, 404);
  });

  return app.route("/", consentRoute());
}

function consentRoute() {
  const app = new Hono<TrainingEnv>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono provides a mutable request context.
  app.post("/share/request", async (c) => {
    const form = formSchema.safeParse(await c.req.parseBody({ all: true }));

    if (!form.success || form.data.code === undefined || form.data.decision === undefined)
      return htmlResponse(shareGonePage(), 404);
    const body = requestSchema.safeParse({ resources: form.data.resources });

    if (!body.success && form.data.decision === "accept")
      return htmlResponse(decisionPage("Bitte mindestens einen Bereich auswählen."), 400);

    const result = await decideRequest(
      c.env.DB,
      identityGate(c.env),
      c.get("userId"),
      form.data.code,
      form.data.decision === "accept" && body.success ? body.data.resources : "decline",
    );

    if (result === "gone") return htmlResponse(shareGonePage(), 404);

    if (result === "unavailable" || result === "incomplete")
      return htmlResponse(shareUnavailablePage(result), 503);

    return htmlResponse(
      decisionPage(result === "accepted" ? "Freigabe erteilt" : "Anfrage abgelehnt"),
    );
  });

  return app;
}
