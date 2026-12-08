import {
  clearedOauthReturnCookie,
  clearedOidcStateCookie,
  clearedSignupCookie,
  isSecure,
  issueSession,
  oauthReturnPath,
  sessionCookie,
} from "../auth";
import { clearedExportReturnCookie, exportReturnPath } from "../export-cookie";
import { clearedShareReturnCookie, shareReturnPath } from "../share-cookie";
import type { LoginClient } from "../db/users";
import { appHandoffRedirect } from "./app-login";

/** The signed-in token page. `/` is the public landing page. */
export const DASHBOARD_PATH = "/dashboard";

/**
 * Where a verified identity goes: the browser gets a session cookie and the dashboard, or the MCP
 * authorization it started from; the app gets a handoff code. Both login cookies are cleared.
 */
export async function finishLogin(
  db: Readonly<D1Database>,
  userId: string,
  client: LoginClient,
  request: Readonly<{ url: string; cookie: string | null }>,
): Promise<Response> {
  const url = request.url;
  const secure = isSecure(url);
  const nowIso = new Date().toISOString();
  const headers = new Headers();

  headers.append("Set-Cookie", clearedOidcStateCookie(secure));
  headers.append("Set-Cookie", clearedSignupCookie(secure));

  if (client === "ios" || client === "android") {
    headers.set("location", await appHandoffRedirect(db, userId, client, nowIso));
  } else {
    const resume = oauthReturnPath(request.cookie);
    const share = shareReturnPath(request.cookie);
    const exportPage = exportReturnPath(request.cookie);

    headers.append("Set-Cookie", sessionCookie(await issueSession(db, userId, nowIso), secure));

    if (resume !== undefined) headers.append("Set-Cookie", clearedOauthReturnCookie(secure));

    if (share !== undefined) headers.append("Set-Cookie", clearedShareReturnCookie(secure));

    if (exportPage !== undefined) headers.append("Set-Cookie", clearedExportReturnCookie(secure));

    headers.set("location", resume ?? share ?? exportPage ?? DASHBOARD_PATH);
  }

  return new Response(null, { status: 302, headers });
}
