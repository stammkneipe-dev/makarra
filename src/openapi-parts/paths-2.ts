export const paths2 = {
  "/api/profile": {
    get: {
      summary: "The requesting user's profile",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Profile",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Profile",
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
    patch: {
      summary:
        "Update display_name, height_cm, weekly_strength_target, bar_weight_kg, enabled_plates_kg, plate_colors, or limited_joints",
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
                display_name: {
                  type: "string",
                  minLength: 1,
                  maxLength: 80,
                },
                height_cm: {
                  type: ["integer", "null"],
                  minimum: 100,
                  maximum: 250,
                },
                weekly_strength_target: {
                  type: "integer",
                  minimum: 1,
                  maximum: 14,
                },
                bar_weight_kg: {
                  type: "number",
                  minimum: 0,
                  maximum: 50,
                  description: "Bar weight in kg, 0 to 50 in 0.5 steps (ADR-029).",
                },
                enabled_plates_kg: {
                  type: "array",
                  items: { type: "number", enum: [25, 20, 15, 10, 5, 2.5, 1.25] },
                  maxItems: 7,
                  description: "Plate denominations the user has (ADR-029). Empty means none.",
                },
                plate_colors: {
                  type: "object",
                  additionalProperties: {
                    type: "string",
                    enum: [
                      "red",
                      "blue",
                      "yellow",
                      "green",
                      "white",
                      "black",
                      "silver",
                      "orange",
                      "purple",
                    ],
                  },
                  description:
                    "Color overrides by plate kg as string; absent keys use the standard color. Unknown keys are ignored (ADR-029).",
                },
                limited_joints: {
                  type: "array",
                  items: {
                    type: "string",
                    enum: [
                      "knee",
                      "shoulder",
                      "lower_back",
                      "hip",
                      "ankle",
                      "wrist",
                      "elbow",
                      "neck",
                    ],
                  },
                  maxItems: 8,
                  description:
                    "Joints or body areas to spare (issue #438). New plans and templates leave out exercises with a reviewed high load; existing plans are untouched.",
                },
              },
            },
          },
        },
      },
      responses: {
        "200": {
          description: "Updated profile",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Profile",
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
  "/api/tokens": {
    get: {
      summary:
        "List the user's stk_ keys and ft_ tokens, newest first. Values are never returned. While the identity service is unreachable, only ft_ tokens are listed.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Token list",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["tokens"],
                properties: {
                  tokens: {
                    type: "array",
                    items: {
                      $ref: "#/components/schemas/ApiTokenInfo",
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
      summary:
        "Mint an stk_ API key in Ory Talos, valid one year. The value is shown exactly once.",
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
              required: ["name"],
              properties: {
                name: {
                  type: "string",
                  minLength: 1,
                  maxLength: 80,
                },
              },
            },
          },
        },
      },
      responses: {
        "201": {
          description: "Created token with its one-time value",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/ApiTokenCreated",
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
        "503": {
          description: "Identity service unreachable; retry",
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
