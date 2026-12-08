import type { OAuthHelpers } from "@cloudflare/workers-oauth-provider";
import { OAuthAuthorizationServer } from "@cloudflare/workers-oauth-provider";
import { z } from "zod";

/** The authorize page is ours (src/routes/oauth.ts); token and registration are the library's. */
export const AUTHORIZE_PATH = "/oauth/authorize";
export const TOKEN_PATH = "/oauth/token";
export const REGISTER_PATH = "/oauth/register";
export const MCP_PATH = "/mcp";

/** What a grant carries to /mcp. The user id is the D1 users.id, a UUID without ':'. */
export const grantPropsSchema = z.object({ userId: z.string().min(1) });

export type GrantProps = z.infer<typeof grantPropsSchema>;

/** The one protected resource: MCP on this Worker's origin. */
export function mcpResource(issuer: string): string {
  return issuer + MCP_PATH;
}

/**
 * The OAuth authorization server for MCP clients (ADR-008). Built per request like the Hono app,
 * because the issuer comes from the environment. No scopes: a grant reads and writes, like an
 * ft_ token, and the consent page says so.
 */
export function authorizationServer(issuer: string): OAuthAuthorizationServer<Env> {
  return new OAuthAuthorizationServer<Env>({
    issuer,
    resources: [mcpResource(issuer)],
    authorizeEndpoint: AUTHORIZE_PATH,
    tokenEndpoint: TOKEN_PATH,
    clientRegistrationEndpoint: REGISTER_PATH,
  });
}

/** Seconds a refused registration waits; the limiter's window is one minute. */
const REGISTER_RETRY_AFTER_SECONDS = "60";

/**
 * Registration is public (RFC 7591) so MCP connect cards work without setup. Each client IP gets a
 * few registrations a minute; a burst beyond that is answered here, before a client reaches KV.
 * Requests without CF-Connecting-IP (local dev) share one bucket. Unused clients still expire
 * after the library's 90-day registration TTL.
 */
export async function registrationRefusal(
  attempt: Readonly<{ method: string; clientIp: string | null }>,
  limiter: Readonly<RateLimit>,
): Promise<Response | undefined> {
  if (attempt.method !== "POST") return undefined;

  const { success } = await limiter.limit({ key: attempt.clientIp ?? "unknown" });

  if (success) return undefined;

  return Response.json(
    {
      error: "temporarily_unavailable",
      error_description: "Too many client registrations. Try again later.",
    },
    {
      status: 429,
      headers: { "Cache-Control": "no-store", "Retry-After": REGISTER_RETRY_AFTER_SECONDS },
    },
  );
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the library reads OAUTH_KV from the runtime's mutable Env type.
export function oauthHelpers(env: Env): OAuthHelpers {
  return authorizationServer(env.OAUTH_ISSUER).getOAuthApi(env);
}
