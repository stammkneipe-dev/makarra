import type { OAuthResourceTokenValidation } from "@cloudflare/workers-oauth-provider";
import { OAuthResourceServer } from "@cloudflare/workers-oauth-provider";
import { createApp } from "./app";
import { apiTokenUser } from "./auth";
import { mcpResponse } from "./mcp/server";
import type { GrantProps } from "./oauth";
import {
  authorizationServer,
  grantPropsSchema,
  MCP_PATH,
  mcpResource,
  REGISTER_PATH,
  TOKEN_PATH,
} from "./oauth";

const AUTHORIZATION_SERVER_PATHS: ReadonlySet<string> = new Set([
  "/.well-known/oauth-authorization-server",
  TOKEN_PATH,
  REGISTER_PATH,
]);

const RESOURCE_METADATA_PREFIX = "/.well-known/oauth-protected-resource";

type Validation = OAuthResourceTokenValidation<GrantProps> | null;

/**
 * /mcp takes two kinds of bearer token. An ft_ API token (Grok Bot's header setup) is recognised by
 * its prefix and checked against D1 exactly like /api/*. Anything else goes to the OAuth
 * authorization server, whose tokens are `userId:grantId:secret` and never start with ft_.
 */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the library reads OAUTH_KV from the runtime's mutable Env type.
async function validateMcpToken(env: Env, resource: string, token: string): Promise<Validation> {
  if (token.startsWith("ft_")) {
    const user = await apiTokenUser(env.DB, token);

    return user === undefined ? null : { props: { userId: user.userId }, audience: resource };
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
      fetch: (request, env, context) =>
        mcpResponse(request, { db: env.DB, userId: context.props.userId, clock: Date.now }),
    },
  });
}

/**
 * Routes a request: /mcp and its RFC 9728 metadata to the resource server, the token, registration,
 * and RFC 8414 metadata endpoints to the authorization server, everything else to the Hono app.
 */
// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the ExportedHandler contract fixes the runtime's mutable Request, Env, and ExecutionContext types.
export function serve(request: Request, env: Env, context: ExecutionContext): Promise<Response> {
  const { pathname } = new URL(request.url);

  if (pathname === MCP_PATH || pathname.startsWith(RESOURCE_METADATA_PREFIX))
    return mcpResourceServer(env.OAUTH_ISSUER).fetch(request, env, context);

  if (AUTHORIZATION_SERVER_PATHS.has(pathname))
    return authorizationServer(env.OAUTH_ISSUER).fetch(request, env, context);

  return Promise.resolve(createApp().fetch(request, env, context));
}
