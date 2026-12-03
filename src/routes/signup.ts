import { Hono } from "hono";
import {
  clearedOidcStateCookie,
  isSecure,
  LOGIN_TRANSACTION_TTL_SECONDS,
  mintSessionToken,
  readCookie,
  sha256Hex,
  SIGNUP_COOKIE,
  signupCookie,
} from "../auth";
import { signupConfirmPage } from "../dashboard/login";
import { insertPendingSignup, takePendingSignup } from "../db/legacy-link";
import type { LoginClient } from "../db/users";
import { htmlResponse, loginRedirect } from "../http";
import { confirmSignup } from "../identity";
import type { IdentityClaims } from "../oidc";
import { finishLogin } from "./login-finish";

/**
 * Parks a first login that found no legacy account and asks before creating one (ADR-015). The
 * browser keeps the signup code in ft_signup; D1 keeps only its hash.
 */
export async function askBeforeSignup(
  db: Readonly<D1Database>,
  identity: IdentityClaims,
  client: LoginClient,
  url: string,
): Promise<Response> {
  const code = mintSessionToken();
  const now = Date.now();

  await insertPendingSignup(db, {
    codeHash: await sha256Hex(code),
    issuer: identity.iss,
    subject: identity.sub,
    email: identity.email,
    client,
    createdAt: new Date(now).toISOString(),
    expiresAt: new Date(now + LOGIN_TRANSACTION_TTL_SECONDS * 1000).toISOString(),
  });

  const response = htmlResponse(signupConfirmPage(identity.email));
  const secure = isSecure(url);

  response.headers.append("Set-Cookie", clearedOidcStateCookie(secure));
  response.headers.append("Set-Cookie", signupCookie(code, secure));
  response.headers.set("Cache-Control", "no-store");

  return response;
}

/** POST /auth/signup: "Neues Konto anlegen" on the confirmation page, once per pending login. */
export function signupRoutes(): Hono<{ Bindings: Env }> {
  const app = new Hono<{ Bindings: Env }>();

  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is a mutable router type that no readonly mapping can express.
  app.post("/auth/signup", async (c) => {
    const cookie = c.req.raw.headers.get("Cookie");
    const code = readCookie(cookie, SIGNUP_COOKIE);

    if (code === undefined || code === "") return loginRedirect("expired");

    const nowIso = new Date().toISOString();
    const signup = await takePendingSignup(c.env.DB, await sha256Hex(code), nowIso);

    if (signup === undefined) return loginRedirect("expired");

    const userId = await confirmSignup(c.env.DB, signup, nowIso);

    return finishLogin(c.env.DB, userId, signup.client, { url: c.req.url, cookie });
  });

  return app;
}
