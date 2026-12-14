import type { ErrorBody, ErrorCode } from "./types";

export function errorBody(code: ErrorCode, message: string): ErrorBody {
  return { error: { code, message } };
}

export function unauthorizedBody(): ErrorBody {
  return errorBody("unauthorized", "A valid bearer token or session is required.");
}

/**
 * The identity gate could not answer; the key or share may be fine, so the client retries. The code
 * stays `internal` (503) because installed app builds know no other code for a server-side failure.
 */
export function unavailableBody(): ErrorBody {
  return {
    error: {
      code: "internal",
      message: "The identity service is unreachable. Try again shortly.",
      details: { reason: "identity_unavailable" },
    },
  };
}

/**
 * 426: the app build is below its platform's minimum. The app shows a blocking update screen and
 * keeps the session and the outbox, so an update continues where it stopped.
 */
export function clientOutdatedBody(
  platform: string,
  minimum: string,
  storeUrl: string | undefined,
): ErrorBody {
  const details =
    storeUrl === undefined ? { platform, minimum } : { platform, minimum, store_url: storeUrl };

  return {
    error: {
      code: "client_outdated",
      message: "This app version is no longer supported. Please update.",
      details,
    },
  };
}

export function validationError(
  message: string,
  issues: readonly { readonly path: string; readonly message: string }[],
): ErrorBody {
  return { error: { code: "validation", message, details: { issues: [...issues] } } };
}

export function escapeHtml(value: string): string {
  return value
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

export function htmlPage(title: string, body: string): string {
  const safeTitle = escapeHtml(title);

  return [
    "<!doctype html>",
    '<html lang="de"><head><meta charset="utf-8">',
    '<meta name="viewport" content="width=device-width, initial-scale=1">',
    // Login, dashboard, and token pages must not compete with the public landing page in search.
    '<meta name="robots" content="noindex,nofollow">',
    `<title>${safeTitle}</title></head>`,
    `<body><main>${body}</main></body></html>`,
  ].join("");
}

export function htmlResponse(body: string, status = 200): Response {
  return new Response(body, {
    status,
    headers: { "content-type": "text/html; charset=utf-8" },
  });
}

export type LoginErrorReason =
  | "email_not_verified"
  | "expired"
  | "invalid_callback"
  | "legacy_unmatched"
  | "provider"
  | "state";

export function loginRedirect(reason: LoginErrorReason): Response {
  return new Response(null, { status: 302, headers: { location: `/login?error=${reason}` } });
}
