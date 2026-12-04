export const paths12 = {
  "/api/stats/weeks": {
    get: {
      summary:
        "Strength sessions per ISO week against the target. Bike rides and swims are separate.",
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
        {
          name: "target",
          in: "query",
          schema: {
            type: "integer",
            minimum: 1,
            maximum: 14,
          },
        },
      ],
      responses: {
        "200": {
          description: "Weeks",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/WeeksResponse",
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
  "/api/plans": {
    get: {
      summary: "Training plans, oldest planned_on first",
      description: "Both date bounds are inclusive. The app reads today's plan with from=to=today.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      parameters: [
        {
          name: "from",
          in: "query",
          schema: {
            type: "string",
            format: "date",
          },
        },
        {
          name: "to",
          in: "query",
          schema: {
            type: "string",
            format: "date",
          },
        },
      ],
      responses: {
        "200": {
          description: "Plans",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["plans"],
                properties: {
                  plans: {
                    type: "array",
                    items: {
                      $ref: "#/components/schemas/Plan",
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
    post: {
      summary: "Create a training plan",
      description:
        "For a coach agent planning a session ahead of time. Only global or own strength and cardio exercises can be planned: unknown ids are 404, bike exercises 409. A cardio set needs duration_s, a strength set must not have it; a mismatch is 400. A repeated client_request_id returns 200 with the existing plan and header X-Idempotent-Replay: true.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      requestBody: {
        required: true,
        content: {
          "application/json": {
            schema: {
              $ref: "#/components/schemas/PlanCreate",
            },
          },
        },
      },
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
                $ref: "#/components/schemas/Plan",
              },
            },
          },
        },
        "201": {
          description: "Created",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Plan",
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
        "404": {
          description: "Unknown exercise",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Error",
              },
            },
          },
        },
        "409": {
          description: "Not a strength exercise",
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
