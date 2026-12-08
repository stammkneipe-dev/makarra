export const paths1 = {
  "/login": {
    get: {
      summary: "Login page with one button per configured OIDC provider",
      security: [],
      responses: {
        "200": {
          description: "HTML login page. No training data.",
        },
      },
    },
  },
  "/auth/oidc/{provider}/start": {
    parameters: [
      {
        name: "provider",
        in: "path",
        required: true,
        schema: {
          type: "string",
        },
      },
    ],
    get: {
      summary: "Begin the OIDC authorization code flow with PKCE",
      description:
        "Creates a one-time login transaction and redirects to the provider. Sets an HttpOnly ft_oidc cookie holding the state. client=ios and client=android make the callback hand the app a code instead of a session cookie. A removed provider listed in OIDC_PROVIDER_ALIASES (access=ory) redirects to its target's start path with the same query.",
      security: [],
      parameters: [
        {
          name: "client",
          in: "query",
          required: false,
          schema: { type: "string", enum: ["web", "ios", "android"], default: "web" },
        },
      ],
      responses: {
        "302": {
          description:
            "Redirect to the provider's authorization endpoint, or for an aliased provider to /auth/oidc/{target}/start",
        },
        "404": {
          description: "Unknown provider, HTML error page",
        },
      },
    },
  },
  "/auth/oidc/{provider}/callback": {
    parameters: [
      {
        name: "provider",
        in: "path",
        required: true,
        schema: {
          type: "string",
        },
      },
    ],
    get: {
      summary: "OIDC callback",
      description:
        "Exchanges the code with PKCE, verifies the ID token, requires a verified email, creates or reuses the user, sets ft_session, clears ft_oidc. While OIDC_LEGACY_LINK_ISSUER is set, a first login of another issuer links to the one legacy account with the same verified email, refuses several matches or an account already linked (error=legacy_unmatched), and asks before creating an account when nothing matches.",
      security: [],
      responses: {
        "302": {
          description:
            "Redirect to /dashboard with ft_session on success (web), to makarra://auth/finish?code=… (ios), or to /login?error=… on failure",
        },
        "200": {
          description:
            "HTML page asking to create a new account; sets the HttpOnly ft_signup cookie for POST /auth/signup",
        },
      },
    },
  },
  "/logout": {
    post: {
      summary: "Delete the login session and clear the cookie",
      security: [],
      responses: {
        "302": {
          description: "Redirect to /login",
        },
      },
    },
  },
  "/dashboard": {
    get: {
      summary: "German token dashboard, noindex and Cache-Control no-store",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "HTML dashboard",
        },
        "302": {
          description: "Redirect to /login without a valid session",
        },
      },
    },
  },
  "/oauth/authorize": {
    get: {
      summary: "OAuth 2.1 authorization consent page for connected MCP apps",
      description:
        "Validates the OAuth authorization request; redirects to OIDC login when no browser session is active, otherwise renders the German consent page.",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "HTML consent page",
        },
        "302": {
          description: "Redirect to OIDC login or back to the client with an error",
        },
        "400": {
          description: "Invalid OAuth authorization request or client metadata",
        },
      },
    },
    post: {
      summary: "Submit the OAuth 2.1 consent decision",
      description:
        "Form fields handle, csrf, and decision (allow or deny). Redirects back to the OAuth client with an authorization code or access_denied.",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "302": {
          description: "Redirect to the client callback",
        },
        "400": {
          description: "Invalid form or CSRF mismatch",
        },
        "401": {
          description: "No active browser session",
        },
      },
    },
  },
  "/oauth/grants/{id}/revoke": {
    parameters: [
      {
        name: "id",
        in: "path",
        required: true,
        schema: {
          type: "string",
        },
      },
    ],
    post: {
      summary: "Revoke a connected OAuth app grant from the dashboard",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "302": {
          description: "Redirect back to /dashboard",
        },
        "401": {
          description: "Unauthorized",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Error",
              },
            },
          },
        },
      },
    },
  },
  "/tokens": {
    post: {
      summary: "Create an API token from a browser form",
      description: "Form field name. The page shows the token value exactly once.",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "HTML page showing the new token once",
        },
        "302": {
          description: "Redirect to /login without a valid session",
        },
      },
    },
  },
  "/tokens/{id}/revoke": {
    parameters: [
      {
        name: "id",
        in: "path",
        required: true,
        schema: {
          type: "string",
        },
      },
    ],
    post: {
      summary: "Revoke an API token from a browser form",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "HTML page without the token",
        },
        "302": {
          description: "Redirect to /login without a valid session",
        },
      },
    },
  },
  "/openapi.json": {
    get: {
      summary: "This document",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "OpenAPI document",
          content: {
            "application/json": {
              schema: {
                type: "object",
                description: "This OpenAPI 3.1 document.",
              },
            },
          },
        },
        "401": {
          description: "Unauthorized",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Error",
              },
            },
          },
        },
      },
    },
  },
  "/api/health": {
    get: {
      summary: "Liveness, the only public API route",
      security: [],
      responses: {
        "200": {
          description: "OK",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Health",
              },
            },
          },
        },
      },
    },
  },
};
