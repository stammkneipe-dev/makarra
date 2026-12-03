export const paths14 = {
  "/auth/signup": {
    post: {
      summary: "Confirm a new account after a login without a legacy match",
      description:
        "Only while the legacy takeover runs (ADR-015). Needs the ft_signup cookie from the confirmation page; it is single-use and expires after 5 minutes. Finishes the login like the callback.",
      security: [],
      responses: {
        "302": {
          description:
            "Redirect to /dashboard with ft_session (web), to makarra://auth/finish?code=… (ios), or to /login?error=expired",
        },
      },
    },
  },
  "/auth/app/exchange": {
    post: {
      summary: "Trade an app login code for an API token",
      description:
        "The iOS app starts the login with /auth/oidc/{provider}/start?client=ios. After the provider, the callback redirects to makarra://auth/finish?code=… instead of setting a session cookie. The code is single-use and expires after 60 seconds. The token is an ordinary API token with source app; revoke it like any other.",
      security: [],
      requestBody: {
        required: true,
        content: {
          "application/json": {
            schema: {
              type: "object",
              additionalProperties: false,
              required: ["code"],
              properties: {
                code: { type: "string", minLength: 1, maxLength: 200 },
                device_name: {
                  type: "string",
                  minLength: 1,
                  maxLength: 80,
                  description: "Shown in the token list. Default iPhone.",
                },
              },
            },
          },
        },
      },
      responses: {
        "200": {
          description: "The token, shown once. Cache-Control: no-store.",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["token"],
                properties: { token: { type: "string", pattern: "^ft_[A-Za-z0-9_-]{43}$" } },
              },
            },
          },
        },
        "400": {
          description: "Malformed body",
          content: { "application/json": { schema: { $ref: "#/components/schemas/Error" } } },
        },
        "401": {
          description: "Unknown, used, or expired code",
          content: { "application/json": { schema: { $ref: "#/components/schemas/Error" } } },
        },
      },
    },
  },
};
