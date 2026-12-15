// Machine settings per exercise (#94).
const bearer = [{ bearerAuth: [] }];

function errorResponse(description: string) {
  return {
    description,
    content: { "application/json": { schema: { $ref: "#/components/schemas/Error" } } },
  };
}

const settingsResponse = {
  description: "The user's list for the exercise; empty when none is stored",
  content: {
    "application/json": { schema: { $ref: "#/components/schemas/ExerciseSettings" } },
  },
};

const settingText = { type: "string", minLength: 1, maxLength: 24 };

const settingsArray = {
  type: "array",
  maxItems: 5,
  description: "Display order. Labels are unique per exercise, case-insensitive.",
  items: { $ref: "#/components/schemas/ExerciseSetting" },
};

export const exerciseSettingsPaths = {
  "/api/exercises/{id}/settings": {
    parameters: [{ name: "id", in: "path", required: true, schema: { type: "string" } }],
    get: {
      summary: "Machine settings the user remembers for a catalog or own exercise",
      security: bearer,
      responses: {
        "200": settingsResponse,
        "401": errorResponse("Unauthorized"),
        "404": errorResponse("Missing"),
      },
    },
    put: {
      summary: "Replace the machine settings of an exercise; [] clears them",
      security: bearer,
      requestBody: {
        content: {
          "application/json": {
            schema: {
              type: "object",
              required: ["settings"],
              additionalProperties: false,
              properties: { settings: settingsArray },
            },
          },
        },
      },
      responses: {
        "200": settingsResponse,
        "400": errorResponse("Validation"),
        "401": errorResponse("Unauthorized"),
        "404": errorResponse("Missing"),
      },
    },
  },
};

export const exerciseSettingsSchemas = {
  ExerciseSetting: {
    type: "object",
    required: ["label", "value"],
    additionalProperties: false,
    properties: {
      label: { ...settingText, examples: ["Sitz"] },
      value: { ...settingText, examples: ["4"] },
    },
  },
  ExerciseSettings: {
    type: "object",
    required: ["exercise_id", "settings", "updated_at"],
    properties: {
      exercise_id: { type: "string" },
      settings: settingsArray,
      updated_at: { type: ["string", "null"], format: "date-time" },
    },
  },
};

// Gym profiles are user settings too; re-exported here so src/openapi.ts keeps one import per area.
export { gymPaths, gymSchemas } from "./gyms";
