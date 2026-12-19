import { localeParameter } from "./exercise-locale";

export const paths4 = {
  "/api/exercises": {
    get: {
      summary: "Global catalog rows plus the user's own exercises",
      security: [
        {
          bearerAuth: [],
        },
      ],
      parameters: [
        {
          name: "include_archived",
          in: "query",
          required: false,
          schema: { type: "string", enum: ["true", "false"], default: "false" },
          description: "true also lists the user's archived own exercises.",
        },
        {
          name: "fields",
          in: "query",
          required: false,
          schema: { type: "string", enum: ["full", "summary"], default: "full" },
          description:
            "summary leaves the steps out (ExerciseSummary), a fraction of the bytes; GET /api/exercises/{id} has them. Unknown values are 400.",
        },
        {
          name: "gym",
          in: "query",
          required: false,
          schema: { type: "string", enum: ["all", "active"], default: "all" },
          description:
            "active: only exercises the active gym shows (ADR-038): denied ones go, allowed ones stay, the rest need their equipment. Own exercises and unmapped catalog rows always stay.",
        },
        localeParameter,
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
                      anyOf: [
                        { $ref: "#/components/schemas/Exercise" },
                        { $ref: "#/components/schemas/ExerciseSummary" },
                      ],
                      description: "Exercise by default, ExerciseSummary with fields=summary.",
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
              required: ["name", "kind"],
              properties: {
                id: {
                  type: "string",
                },
                name: {
                  type: "string",
                  minLength: 1,
                  maxLength: 80,
                },
                kind: {
                  type: "string",
                  enum: ["strength", "bike", "cardio"],
                },
                muscles: {
                  type: "array",
                  maxItems: 4,
                  items: { $ref: "#/components/schemas/ExerciseMuscle" },
                  description:
                    "Strength only: exactly one primary and at most three secondary muscles. muscle_group follows the primary muscle.",
                },
                muscle_group: {
                  type: "string",
                  enum: ["chest", "back", "shoulders", "arms", "core", "legs", "cardio"],
                  description:
                    "Without muscles a strength exercise needs a body group; chest, back, shoulders and core also set muscles.",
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
                notes: {
                  type: ["string", "null"],
                  maxLength: 500,
                },
                measure: {
                  type: "string",
                  enum: ["reps", "time"],
                  description:
                    "Strength only; default reps. time: sets hold duration_s. Cannot change once the exercise is used.",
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
          description:
            "details.reason catalog_name or own_name: an exercise with this name exists, details.id names it. id_taken: the chosen id exists.",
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
