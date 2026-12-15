export const paths7 = {
  "/api/exercises/{id}/similar": {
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
    get: {
      summary: "Similar exercises to swap in",
      description:
        "Swap suggestions for a running workout: same primary muscle and the same set shape (reps, hold, or cardio), archived exercises and the exercise itself left out. Exercises whose equipment the active gym has come first (#291), then more shared secondary muscles, then exercises the user has trained, most recent first, then name. The app may filter its cached catalog by primary muscle when offline.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      parameters: [
        {
          name: "limit",
          in: "query",
          schema: {
            type: "integer",
            minimum: 1,
            maximum: 100,
            default: 20,
          },
        },
      ],
      responses: {
        "200": {
          description: "Ranked suggestions",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["suggestions"],
                properties: {
                  suggestions: {
                    type: "array",
                    items: {
                      $ref: "#/components/schemas/ExerciseSuggestion",
                    },
                  },
                },
              },
            },
          },
        },
        "400": {
          description: "Invalid query",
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
        "404": {
          description: "Missing exercise",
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
  "/api/exercises/{id}/progression": {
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
    get: {
      summary: "Next reps or next weight from the latest sets",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Suggestion",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["exercise_id", "suggestion"],
                properties: {
                  exercise_id: {
                    type: "string",
                  },
                  suggestion: {
                    $ref: "#/components/schemas/Progression",
                  },
                },
              },
            },
          },
        },
        "400": {
          description: "Not a strength exercise",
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
        "404": {
          description: "Missing",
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
  "/api/sessions": {
    get: {
      summary: "Recent sessions, newest performed_on first",
      security: [
        {
          bearerAuth: [],
        },
      ],
      parameters: [
        {
          name: "limit",
          in: "query",
          schema: {
            type: "integer",
            minimum: 1,
            maximum: 100,
            default: 20,
          },
        },
        {
          name: "type",
          in: "query",
          schema: {
            type: "string",
            enum: ["strength", "bike", "swim"],
          },
        },
        {
          name: "include",
          in: "query",
          description:
            "Without type, swim sessions are left out unless include=swim: app versions before ADR-017 cannot decode them.",
          schema: {
            const: "swim",
          },
        },
        {
          name: "before",
          in: "query",
          schema: {
            type: "string",
            format: "date",
          },
        },
      ],
      responses: {
        "200": {
          description: "Sessions",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["sessions"],
                properties: {
                  sessions: {
                    type: "array",
                    items: {
                      $ref: "#/components/schemas/Session",
                    },
                  },
                },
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
    post: {
      summary: "Log a strength, bike, or swim session",
      description:
        "A strength session takes strength and cardio exercises. A cardio set needs duration_s and gets reps 1 and weight_kg 0 when they are omitted; a strength set needs reps and weight_kg and must not have duration_s; a set of a time exercise needs duration_s (seconds held), gets reps 1 and weight_kg 0 when omitted. A set takes optional set_type (normal, drop, failure, rest_pause), rpe (1 to 10, half steps) and rir (0 to 10). A mismatch is 400. A repeated client_request_id returns 200 with the existing session and header X-Idempotent-Replay: true instead of inserting a second one.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Idempotent replay",
          headers: {
            "X-Idempotent-Replay": {
              schema: {
                const: "true",
              },
            },
          },
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Session",
              },
            },
          },
        },
        "201": {
          description: "Created",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Session",
              },
            },
          },
        },
        "400": {
          description: "Validation",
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
