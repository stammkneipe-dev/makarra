const errorResponse = (description: string) => ({
  description,
  content: { "application/json": { schema: { $ref: "#/components/schemas/Error" } } },
});

import { stravaPaths } from "./strava";

export const paths18 = {
  ...stravaPaths,
  "/api/stats/muscles": {
    get: {
      summary: "Sets per muscle group and ISO week",
      description:
        "The same window as GET /api/stats/weeks. Counts work sets of strength exercises in strength sessions; cardio and bike do not count (ADR-011).",
      security: [{ bearerAuth: [] }],
      parameters: [
        {
          name: "weeks",
          in: "query",
          schema: { type: "integer", minimum: 1, maximum: 52, default: 8 },
        },
      ],
      responses: {
        "200": {
          description: "Volume",
          content: {
            "application/json": { schema: { $ref: "#/components/schemas/MuscleVolume" } },
          },
        },
        "400": errorResponse("Validation"),
        "401": errorResponse("Unauthorized"),
      },
    },
  },
};
