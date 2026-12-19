export const schemas4 = {
  Progression: {
    description:
      "Next work suggestion from the latest strength session that contains the exercise. With available weights at the active gym, add_weight uses the heaviest available load at most 2.5 kg above; if the next load is a bigger jump (over 2.5 kg and over 10 %), it asks for 15 reps first; at the top of the range it keeps adding reps (ADR-038).",
    oneOf: [
      {
        type: "object",
        required: ["kind", "sets", "reps"],
        properties: {
          kind: {
            const: "no_history",
          },
          sets: {
            const: 3,
          },
          reps: {
            const: 8,
          },
        },
      },
      {
        type: "object",
        required: ["kind", "weight_kg", "reps", "sets"],
        properties: {
          kind: {
            const: "add_weight",
          },
          weight_kg: {
            type: "number",
          },
          reps: {
            const: 8,
          },
          sets: {
            type: "integer",
          },
        },
      },
      {
        type: "object",
        required: ["kind", "weight_kg", "targets"],
        properties: {
          kind: {
            const: "add_reps",
          },
          weight_kg: {
            type: "number",
          },
          targets: {
            type: "array",
            items: {
              type: "object",
              required: ["set_number", "reps"],
              properties: {
                set_number: {
                  type: "integer",
                },
                reps: {
                  type: "integer",
                },
              },
            },
          },
        },
      },
      {
        type: "object",
        required: ["kind", "sets"],
        properties: {
          kind: {
            const: "repeat",
          },
          sets: {
            type: "array",
            items: {
              type: "object",
              required: ["set_number", "reps", "weight_kg"],
              properties: {
                set_number: {
                  type: "integer",
                },
                reps: {
                  type: "integer",
                },
                weight_kg: {
                  type: "number",
                },
                duration_s: {
                  type: "integer",
                  description:
                    "Time exercise only: the next hold in seconds, 5 s above the last. Weight stays.",
                },
              },
            },
          },
        },
      },
    ],
    discriminator: {
      propertyName: "kind",
    },
  },
  WeeksResponse: {
    type: "object",
    required: ["target", "weeks"],
    properties: {
      target: {
        type: "integer",
      },
      weeks: {
        type: "array",
        items: {
          $ref: "#/components/schemas/WeekStat",
        },
      },
      days: {
        type: "array",
        description:
          "The days of the same window with training, oldest first; rest days are left out. Absent from a Worker before it.",
        items: {
          $ref: "#/components/schemas/TrainingDay",
        },
      },
      milestones: {
        type: "array",
        description:
          "Session and streak ladders over the same window, every step with achieved or not. Absent from a Worker before it.",
        items: {
          $ref: "#/components/schemas/Milestone",
        },
      },
    },
  },
  TrendResponse: {
    type: "object",
    required: [
      "from",
      "to",
      "points",
      "latest",
      "delta_kg",
      "window_delta_kg",
      "slope_kg_per_week",
    ],
    properties: {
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
          $ref: "#/components/schemas/TrendPoint",
        },
      },
      latest: {
        oneOf: [
          {
            $ref: "#/components/schemas/TrendPoint",
          },
          {
            type: "null",
          },
        ],
      },
      delta_kg: {
        type: ["number", "null"],
      },
      window_delta_kg: {
        type: ["number", "null"],
      },
      slope_kg_per_week: {
        type: ["number", "null"],
      },
    },
  },
  Health: {
    type: "object",
    required: ["ok"],
    properties: {
      ok: {
        const: true,
      },
    },
  },
  SetSnapshot: {
    type: "object",
    required: ["weight_kg", "reps", "duration_s", "performed_on", "session_id", "set_number"],
    properties: {
      weight_kg: {
        type: "number",
      },
      reps: {
        type: "integer",
      },
      duration_s: {
        type: ["integer", "null"],
        description: "Seconds held on a time set; null on a rep set.",
      },
      performed_on: {
        type: "string",
        format: "date",
      },
      session_id: {
        type: "string",
      },
      set_number: {
        type: "integer",
      },
    },
  },
};
