const measurementProperties = {
  id: {
    type: "string",
  },
  measured_on: {
    type: "string",
    format: "date",
  },
  kind: {
    type: "string",
    enum: [
      "waist",
      "chest",
      "hips",
      "neck",
      "shoulders",
      "arm_left",
      "arm_right",
      "forearm_left",
      "forearm_right",
      "thigh_left",
      "thigh_right",
      "calf_left",
      "calf_right",
    ],
  },
  value_cm: {
    type: "number",
    minimum: 1,
    maximum: 500,
  },
  notes: {
    type: ["string", "null"],
  },
};

export const measurementSchemas = {
  Measurement: {
    type: "object",
    required: ["id", "measured_on", "kind", "value_cm", "notes", "created_at"],
    properties: {
      ...measurementProperties,
      created_at: {
        type: "string",
        format: "date-time",
      },
    },
  },
  MeasurementCreate: {
    type: "object",
    required: ["measured_on", "kind", "value_cm"],
    properties: {
      measured_on: measurementProperties.measured_on,
      kind: measurementProperties.kind,
      value_cm: measurementProperties.value_cm,
      notes: measurementProperties.notes,
    },
  },
  MeasurementPatch: {
    type: "object",
    properties: {
      measured_on: measurementProperties.measured_on,
      kind: measurementProperties.kind,
      value_cm: measurementProperties.value_cm,
      notes: measurementProperties.notes,
    },
  },
  MeasurementList: {
    type: "object",
    required: ["entries"],
    properties: {
      entries: {
        type: "array",
        items: {
          $ref: "#/components/schemas/Measurement",
        },
      },
    },
  },
  MeasurementPoint: {
    type: "object",
    required: ["id", "measured_on", "value_cm", "notes"],
    properties: {
      id: measurementProperties.id,
      measured_on: measurementProperties.measured_on,
      value_cm: measurementProperties.value_cm,
      notes: measurementProperties.notes,
    },
  },
  MeasurementTrendResponse: {
    type: "object",
    required: [
      "kind",
      "from",
      "to",
      "points",
      "latest",
      "delta_cm",
      "window_delta_cm",
      "slope_cm_per_week",
    ],
    properties: {
      kind: measurementProperties.kind,
      from: {
        type: "string",
        format: "date",
      },
      to: {
        type: "string",
        format: "date",
      },
      points: {
        type: "array",
        items: {
          $ref: "#/components/schemas/MeasurementPoint",
        },
      },
      latest: {
        oneOf: [
          {
            $ref: "#/components/schemas/MeasurementPoint",
          },
          {
            type: "null",
          },
        ],
      },
      delta_cm: {
        type: ["number", "null"],
      },
      window_delta_cm: {
        type: ["number", "null"],
      },
      slope_cm_per_week: {
        type: ["number", "null"],
      },
    },
  },
};
