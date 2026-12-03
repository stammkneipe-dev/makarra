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
        "Creates a one-time login transaction and redirects to the provider. Sets an HttpOnly ft_oidc cookie holding the state. client=ios makes the callback hand the app a code instead of a session cookie. A removed provider listed in OIDC_PROVIDER_ALIASES (access=ory) redirects to its target's start path with the same query.",
      security: [],
      parameters: [
        {
          name: "client",
          in: "query",
          required: false,
          schema: { type: "string", enum: ["web", "ios"], default: "web" },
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
  "/export": {
    get: {
      summary: "The JSON export as a download",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "JSON export document",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Export",
              },
            },
          },
        },
        "302": {
          description: "Redirect to /login without a valid session",
        },
      },
    },
  },
  "/account/delete": {
    post: {
      summary: "Delete the account from a browser form",
      description:
        "Form field email must match the account email. On a match the users row is deleted and every foreign key cascades.",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "302": {
          description: "Redirect to /login after full erasure",
        },
        "400": {
          description: "Email does not match the account",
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
