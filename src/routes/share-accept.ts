import { Hono } from "hono";
import { isSecure, sessionUser } from "../auth";
import { previewRequest } from "../share-requests";
import { consentPage } from "../dashboard/trainer";
import {
  shareAcceptedPage,
  shareGonePage,
  shareInvitationPage,
  shareUnavailablePage,
} from "../dashboard/share-accept";
import { htmlResponse } from "../http";
import { identityGate } from "../identity-gate";
import { shareReturnCookie } from "../share-cookie";
import { shareCodeSchema } from "../share-schemas";
import { acceptInvitation, invitationState, SHARE_ACCEPT_PATH } from "../shares";

/** Invite pages hold a one-time code; no cache may keep them. */
function page(html: string, status = 200): Response {
  const response = htmlResponse(html, status);
  response.headers.set("Cache-Control", "no-store");

  return response;
}

/** Signed out: keep the code across the login, which comes back to this page. */
function loginFirst(code: string, url: string): Response {
  return new Response(null, {
    status: 302,
    headers: {
      location: "/login",
      "set-cookie": shareReturnCookie(code, isSecure(url)),
      "cache-control": "no-store",
    },
  });
}

/**
 * The web page behind an invite link (#81). Signed out, the code waits in the ft_share cookie
 * while the visitor logs in; the login then comes back here. Accepting is a POST, so a link
 * preview in a chat app cannot accept on the invitee's behalf.
 */
export function shareAcceptRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.get(SHARE_ACCEPT_PATH, async (c) => {
    const code = shareCodeSchema.safeParse(c.req.query("code"));

    if (!code.success) return page(shareGonePage(), 404);

    const state = await invitationState(c.env.DB, code.data);

    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (state.kind === "gone") {
      const request = await previewRequest(c.env.DB, code.data, session?.userId ?? "");

      if (request === null) return page(shareGonePage(), 404);

      if (session === undefined) return loginFirst(code.data, c.req.url);
      const response = page(consentPage(request, code.data));
      response.headers.set("Referrer-Policy", "same-origin");
      response.headers.set("Content-Security-Policy", "frame-ancestors 'none'");

      return response;
    }

    if (session === undefined) return loginFirst(code.data, c.req.url);

    const ownLink = state.preview.owner_id === session.userId;

    return page(shareInvitationPage(state.preview, code.data, ownLink));
  });

  return app.route("/", acceptPost());
}

function acceptPost() {
  const app = new Hono<{ Bindings: Env }>();
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post(SHARE_ACCEPT_PATH, async (c) => {
    const session = await sessionUser(c.env.DB, c.req.raw.headers.get("Cookie"));

    if (session === undefined) return c.redirect("/login");

    const form = shareCodeSchema.safeParse((await c.req.parseBody())["code"]);

    if (!form.success) return page(shareGonePage(), 404);

    const gate = identityGate(c.env);
    const outcome = await acceptInvitation(c.env.DB, gate, form.data, session.userId);

    if (outcome.kind === "gone") return page(shareGonePage(), 404);

    if (outcome.kind !== "accepted") return page(shareUnavailablePage(outcome.kind), 503);

    return page(shareAcceptedPage(outcome.preview));
  });

  return app;
}
