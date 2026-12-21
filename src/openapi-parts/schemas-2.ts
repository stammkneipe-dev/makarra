import { measurementSchemas } from "./schemas-measurements";
import { photoSchemas } from "./schemas-photos";

export const schemas2 = {
  ...measurementSchemas,
  ...photoSchemas,
  StrengthSession: {
    type: "object",
    required: ["id", "type", "performed_on", "notes", "exercises", "created_at", "updated_at"],
    properties: {
      id: {
        type: "string",
      },
      client_request_id: {
        type: ["string", "null"],
      },
      performed_on: {
        type: "string",
        format: "date",
      },
      type: {
        const: "strength",
      },
      notes: {
        type: ["string", "null"],
      },
      exercises: {
        type: "array",
        items: {
          $ref: "#/components/schemas/SessionExercise",
        },
      },
      created_at: {
        type: "string",
        format: "date-time",
      },
      updated_at: {
        type: "string",
        format: "date-time",
      },
    },
  },
  BikeSession: {
    type: "object",
    required: ["id", "type", "performed_on", "notes", "duration_min", "created_at", "updated_at"],
    properties: {
      id: {
        type: "string",
      },
      client_request_id: {
        type: ["string", "null"],
      },
      performed_on: {
        type: "string",
        format: "date",
      },
      type: {
        const: "bike",
      },
      notes: {
        type: ["string", "null"],
      },
      duration_min: {
        type: "integer",
      },
      distance_km: {
        type: ["number", "null"],
      },
      kcal: {
        type: ["integer", "null"],
      },
      created_at: {
        type: "string",
        format: "date-time",
      },
      updated_at: {
        type: "string",
        format: "date-time",
      },
    },
  },
  SwimSession: {
    type: "object",
    description:
      "A swim (ADR-017). Pace is duration_min per 100 m of distance_m; laps are distance_m / pool_length_m. Lists without type leave swims out unless include=swim.",
    required: [
      "id",
      "type",
      "performed_on",
      "notes",
      "duration_min",
      "distance_m",
      "pool_length_m",
      "kcal",
      "created_at",
      "updated_at",
    ],
    properties: {
      id: {
        type: "string",
      },
      client_request_id: {
        type: ["string", "null"],
      },
      performed_on: {
        type: "string",
        format: "date",
      },
      type: {
        const: "swim",
      },
      notes: {
        type: ["string", "null"],
      },
      duration_min: {
        type: "integer",
      },
      distance_m: {
        type: ["integer", "null"],
        description: "Whole meters.",
      },
      pool_length_m: {
        type: ["integer", "null"],
        description: "Lap length in meters, 25 or 50 in practice; null in open water or unknown.",
      },
      kcal: {
        type: ["integer", "null"],
      },
      created_at: {
        type: "string",
        format: "date-time",
      },
      updated_at: {
        type: "string",
        format: "date-time",
      },
    },
  },
  Session: {
    oneOf: [
      {
        $ref: "#/components/schemas/StrengthSession",
      },
      {
        $ref: "#/components/schemas/BikeSession",
      },
      {
        $ref: "#/components/schemas/SwimSession",
      },
    ],
  },
  Bodyweight: {
    type: "object",
    required: ["id", "measured_on", "weight_kg", "notes", "created_at"],
    properties: {
      id: {
        type: "string",
      },
      measured_on: {
        type: "string",
        format: "date",
      },
      weight_kg: {
        type: "number",
      },
      notes: {
        type: ["string", "null"],
      },
      created_at: {
        type: "string",
        format: "date-time",
      },
    },
  },
  Profile: {
    type: "object",
    required: [
      "display_name",
      "height_cm",
      "weekly_strength_target",
      "bar_weight_kg",
      "enabled_plates_kg",
      "plate_colors",
      "limited_joints",
      "latest_bodyweight",
    ],
    properties: {
      id: {
        type: "string",
        description:
          "The account id that owns this profile. Optional for older Workers; clients then read GET /api/export user.id.",
      },
      display_name: {
        type: "string",
      },
      height_cm: {
        type: ["integer", "null"],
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
        description: "Bar weight in kg, 0 to 50 in 0.5 steps (ADR-029). Default 20.",
      },
      enabled_plates_kg: {
        type: "array",
        items: { type: "number", enum: [25, 20, 15, 10, 5, 2.5, 1.25] },
        maxItems: 7,
        description: "Plate denominations the user has, largest first (ADR-029). Default all.",
      },
      plate_colors: {
        type: "object",
        additionalProperties: {
          type: "string",
          enum: ["red", "blue", "yellow", "green", "white", "black", "silver", "orange", "purple"],
        },
        description:
          'Color overrides by plate kg as string ("25", "2.5"); absent keys use the standard IWF/IPF color (ADR-029). Unknown keys are ignored.',
      },
      limited_joints: {
        type: "array",
        items: {
          type: "string",
          enum: ["knee", "shoulder", "lower_back", "hip", "ankle", "wrist", "elbow", "neck"],
        },
        maxItems: 8,
        description:
          "Joints or body areas the user marked as limited, in display order (issue #438). Empty means none.",
      },
      latest_bodyweight: {
        oneOf: [
          {
            type: "object",
            required: ["measured_on", "weight_kg"],
            properties: {
              measured_on: {
                type: "string",
                format: "date",
              },
              weight_kg: {
                type: "number",
              },
            },
          },
          {
            type: "null",
          },
        ],
      },
    },
  },
};
