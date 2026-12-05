import { localeParameter } from "./exercise-locale";

export const paths5 = {
  "/api/exercises/{id}": {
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
      summary: "Read a global or own exercise",
      parameters: [localeParameter],
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Exercise",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Exercise",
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
    patch: {
      summary: "Update an own exercise. Global rows answer 409. kind cannot change.",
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
              properties: {
                name: { type: "string", minLength: 1, maxLength: 80 },
                muscles: {
                  type: "array",
                  maxItems: 4,
                  items: { $ref: "#/components/schemas/ExerciseMuscle" },
                },
                muscle_group: {
                  type: "string",
                  enum: ["chest", "back", "shoulders", "arms", "core", "legs", "cardio"],
                },
                equipment: {
                  type: ["string", "null"],
                  enum: [
                    "barbell",
                    "dumbbell",
                    "kettlebell",
                    "cable",
                    "machine",
                    "bodyweight",
                    "band",
                    "other",

                    null,
                  ],
                },
                notes: { type: ["string", "null"], maxLength: 500 },
                measure: {
                  type: "string",
                  enum: ["reps", "time"],
                  description:
                    "Strength only; default reps. time: sets hold duration_s. Cannot change once the exercise is used.",
                },
                video_url: { type: ["string", "null"] },
                archived: {
                  type: "boolean",
                  description: "true archives and keeps an earlier timestamp, false restores.",
                },
              },
            },
          },
        },
      },
      responses: {
        "200": {
          description: "Updated",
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
        "409": {
          description:
            "Global exercise, or a name that exists (details.reason catalog_name or own_name)",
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
    delete: {
      summary: "Delete an own, unused exercise. Global or in use: 409.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Deleted",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Deleted",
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
        "409": {
          description: "Global, or still in use (details.reason in_use)",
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
