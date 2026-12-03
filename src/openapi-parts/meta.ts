export const meta = {
  openapi: "3.1.0",
  info: {
    title: "Makarra",
    version: "1.0.0",
    description:
      "Contract for the multi-user training log on makarra.stammkneipe.dev. Generated from src/openapi.ts by pnpm openapi; a test fails when this file drifts. Browser routes are cookie-authenticated HTML, API routes answer JSON.",
  },
  security: [
    {
      bearerAuth: [],
    },
  ],
  securitySchemes: {
    bearerAuth: {
      type: "http",
      scheme: "bearer",
      description:
        "Per-user API key: stk_ keys from POST /api/tokens or the dashboard (Ory Talos, one year), or older ft_ tokens. Value is shown once. 503 with Retry-After when the identity service cannot vouch for an stk_ key; keep the key and retry.",
    },
    cookieAuth: {
      type: "apiKey",
      in: "cookie",
      name: "ft_session",
      description: "Login session set by the OIDC callback.",
    },
  },
};
