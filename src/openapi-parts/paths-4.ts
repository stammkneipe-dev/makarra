export const paths4 = {
  "/api/exercises": {
    get: {
      summary: "Global catalog rows plus the user's own exercises",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Exercise list",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["exercises"],
                properties: {
                  exercises: {
                    type: "array",
                    items: {
                      $ref: "#/components/schemas/Exercise",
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
      summary: "Create a custom exercise",
      security: [
        {
          bearerAuth: [],
        },
      ],
      requestBody: {
        content: {
          "application/json": {
            schema: {
              type: "object",
              required: ["name", "muscle_group", "kind"],
              properties: {
                id: {
                  type: "string",
                },
                name: {
                  type: "string",
                  minLength: 1,
                  maxLength: 80,
                },
                muscle_group: {
                  type: "string",
                  minLength: 1,
                  maxLength: 40,
                },
                kind: {
                  type: "string",
                  enum: ["strength", "bike", "cardio"],
                },
                video_url: {
                  type: ["string", "null"],
                },
              },
            },
          },
        },
      },
      responses: {
        "201": {
          description: "Created",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Exercise",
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
        "409": {
          description: "Id exists",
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
