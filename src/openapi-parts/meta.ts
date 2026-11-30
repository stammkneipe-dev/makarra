export const meta = {
  openapi: "3.1.0",
  info: {
    title: "Fitness tracker",
    version: "1.0.0",
    description:
      "Contract for the multi-user training log on fit.stammkneipe.dev. Generated from src/openapi.ts by pnpm openapi; a test fails when this file drifts. Browser routes are cookie-authenticated HTML, API routes answer JSON.",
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
        "Per-user API token, minted via POST /api/tokens or the dashboard. Value is shown once.",
    },
    cookieAuth: {
      type: "apiKey",
      in: "cookie",
      name: "ft_session",
      description: "Login session set by the OIDC callback.",
    },
  },
};
