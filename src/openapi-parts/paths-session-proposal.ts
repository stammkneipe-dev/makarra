export const sessionProposalPaths = {
  "/api/session-proposal": {
    get: {
      summary: "Exercises for a session built from muscle groups",
      description:
        "Proposes a session for the tapped muscles (issue #285). Every tapped muscle gets its best exercise first, then the best-ranked rest, at most two per primary muscle while that leaves enough. Primary matches rank above secondary ones; among equal matches a recently trained exercise comes first. Archived, cardio and bike exercises are left out.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      parameters: [
        {
          name: "muscles",
          in: "query",
          required: true,
          description:
            "Tapped muscle ids (ADR-011). Unknown ids are skipped; at least one must remain.",
          schema: {
            type: "array",
            minItems: 1,
            items: {
              type: "string",
              enum: [
                "chest",
                "back",
                "shoulders",
                "biceps",
                "triceps",
                "forearms",
                "quads",
                "hamstrings",
                "glutes",
                "calves",
                "abs",
              ],
            },
          },
          style: "form",
          explode: true,
        },
        {
          name: "limit",
          in: "query",
          schema: {
            type: "integer",
            minimum: 1,
            maximum: 100,
            default: 5,
          },
        },
      ],
      responses: {
        "200": {
          description: "The proposed exercises, best first",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["proposal"],
                properties: {
                  proposal: {
                    type: "array",
                    items: {
                      type: "object",
                      required: ["exercise", "matched_muscles", "last_used_on"],
                      properties: {
                        exercise: {
                          $ref: "#/components/schemas/Exercise",
                        },
                        matched_muscles: {
                          type: "array",
                          description: "Tapped muscles the exercise trains, in taxonomy order.",
                          items: {
                            type: "string",
                          },
                        },
                        last_used_on: {
                          type: ["string", "null"],
                          format: "date",
                          description:
                            "Day of the user's latest session with this exercise, null when never trained.",
                        },
                      },
                    },
                  },
                },
              },
            },
          },
        },
        "400": {
          description: "No known muscle or invalid query",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Error",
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
};
