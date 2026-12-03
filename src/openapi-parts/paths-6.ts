export const paths6 = {
  "/api/exercises/{id}/history": {
    parameters: [
      {
        name: "id",
        in: "path",
        required: true,
        schema: {
          type: "string",
        },
      },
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
    get: {
      summary: "Per-exercise set history, newest first",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "History",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["exercise", "entries"],
                properties: {
                  exercise: {
                    $ref: "#/components/schemas/Exercise",
                  },
                  entries: {
                    type: "array",
                    items: {
                      type: "object",
                      required: ["session_id", "performed_on", "warmup_sets", "sets"],
                      properties: {
                        session_id: {
                          type: "string",
                        },
                        performed_on: {
                          type: "string",
                          format: "date",
                        },
                        warmup_sets: {
                          type: "array",
                          items: {
                            $ref: "#/components/schemas/Set",
                          },
                        },
                        sets: {
                          type: "array",
                          description: "Work sets only.",
                          items: {
                            $ref: "#/components/schemas/Set",
                          },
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
  "/api/exercises/{id}/personal-best": {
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
      summary: "Heaviest set, most reps, and best Epley estimate",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Personal best",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/PersonalBest",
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
};
