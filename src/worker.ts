import type { OAuthResourceTokenValidation } from "@cloudflare/workers-oauth-provider";
import { OAuthResourceServer } from "@cloudflare/workers-oauth-provider";
import { createApp } from "./app";
import { requestLocale } from "./domain/locale";
import { apiKeyAuth } from "./bearer";
import { identityGate } from "./identity-gate";
import { mcpResponse } from "./mcp/server";
import type { GrantProps } from "./oauth";
import {
  authorizationServer,
  grantPropsSchema,
  MCP_PATH,
  mcpResource,
  REGISTER_PATH,
  registrationRefusal,
  TOKEN_PATH,
} from "./oauth";

const AUTHORIZATION_SERVER_PATHS: ReadonlySet<string> = new Set([
  "/.well-known/oauth-authorization-server",
  TOKEN_PATH,
]);

const RESOURCE_METADATA_PREFIX = "/.well-known/oauth-protected-resource";

/** Local dev and tests stay on plain HTTP; every real deployment is served over HTTPS. */
const LOOPBACK_HOSTS: ReadonlySet<string> = new Set(["localhost", "127.0.0.1", "[::1]"]);

/** Plain HTTP gets one permanent redirect to the same URL over HTTPS. */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the runtime's Request is mutable; serve() receives it from ExportedHandler.
function httpsRedirect(request: Request): Response | null {
  const url = new URL(request.url);

  if (url.protocol !== "http:" || LOOPBACK_HOSTS.has(url.hostname)) return null;

  url.protocol = "https:";

  return Response.redirect(url.href, 301);
}

type Validation = OAuthResourceTokenValidation<GrantProps> | null;

/**
 * /mcp takes three kinds of bearer token. API keys (Grok Bot's header setup), `ft_` in D1 and
 * `stk_` in Talos, are recognised by their prefix and checked exactly like /api/*. Anything else
 * goes to the OAuth authorization server, whose tokens are `userId:grantId:secret` and start with
 * neither. A Talos key the gate cannot vouch for throws, which the library answers with a 503.
 */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the library reads OAUTH_KV from the runtime's mutable Env type.
async function validateMcpToken(env: Env, resource: string, token: string): Promise<Validation> {
  if (token.startsWith("ft_") || token.startsWith("stk_")) {
    const auth = await apiKeyAuth(env.DB, identityGate(env), token);

    if (auth.kind === "unavailable") throw new Error("identity gate unavailable");

    return auth.kind === "user" ? { props: { userId: auth.userId }, audience: resource } : null;
  }

  const validated = await authorizationServer(env.OAUTH_ISSUER).validateToken(resource, token, env);
  const props = grantPropsSchema.safeParse(validated?.props);

  if (validated === null || !props.success) return null;

  return {
    props: props.data,
    audience: validated.audience,
    expiresAt: validated.expiresAt,
    scope: validated.scope,
    userId: validated.userId,
    clientId: validated.clientId,
  };
}

function mcpResourceServer(issuer: string): OAuthResourceServer<Env, GrantProps> {
  return new OAuthResourceServer<Env, GrantProps>({
    resourceMetadata: {
      resource: mcpResource(issuer),
      authorization_servers: [issuer],
      resource_name: "Makarra",
    },
    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the library hands its validator the runtime's mutable Env.
    validateToken: (env) => (resource, token) => validateMcpToken(env, resource, token),
    handler: {
      // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the library's handler contract passes the runtime's mutable Request, Env, and context.
      fetch: (request, env, context) => {
        const url = new URL(request.url);

        return mcpResponse(request, {
          db: env.DB,
          userId: context.props.userId,
          clock: Date.now,
          gate: identityGate(env),
          locale: requestLocale(
            url.searchParams.get("locale") ?? undefined,
            request.headers.get("Accept-Language") ?? undefined,
          ),
        });
      },
    },
  });
}

/**
 * Routes a request: /mcp and its RFC 9728 metadata to the resource server, the token, registration,
 * and RFC 8414 metadata endpoints to the authorization server, everything else to the Hono app.
 */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the ExportedHandler contract fixes the runtime's mutable Request, Env, and ExecutionContext types.
export function serve(request: Request, env: Env, context: ExecutionContext): Promise<Response> {
  const redirect = httpsRedirect(request);

  if (redirect !== null) return Promise.resolve(redirect);

  const { pathname } = new URL(request.url);

  if (pathname === MCP_PATH || pathname.startsWith(RESOURCE_METADATA_PREFIX))
    return mcpResourceServer(env.OAUTH_ISSUER).fetch(request, env, context);

  if (pathname === REGISTER_PATH) return register(request, env, context);

  if (AUTHORIZATION_SERVER_PATHS.has(pathname))
    return authorizationServer(env.OAUTH_ISSUER).fetch(request, env, context);

  return Promise.resolve(createApp().fetch(request, env, context));
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the library's fetch takes the runtime's mutable Request, Env, and ExecutionContext types.
async function register(request: Request, env: Env, context: ExecutionContext): Promise<Response> {
  const refusal = await registrationRefusal(
    { method: request.method, clientIp: request.headers.get("CF-Connecting-IP") },
    env.OAUTH_REGISTER_LIMIT,
  );

  return refusal ?? authorizationServer(env.OAUTH_ISSUER).fetch(request, env, context);
}
