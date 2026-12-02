export const paths15 = {
  "/api/stats/progression": {
    get: {
      summary: "Progression of every strength exercise trained in the last weeks",
      description:
        "One row per strength exercise the user trained in the Berlin week that contains today and the previous weeks - 1 weeks, most recently trained first. suggestion is the same as GET /api/exercises/{id}/progression.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      parameters: [
        {
          name: "weeks",
          in: "query",
          schema: {
            type: "integer",
            minimum: 1,
            maximum: 52,
            default: 8,
          },
        },
      ],
      responses: {
        "200": {
          description: "Exercises",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["exercises"],
                properties: {
                  exercises: {
                    type: "array",
                    items: {
                      $ref: "#/components/schemas/ExerciseProgress",
                    },
                  },
                },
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
