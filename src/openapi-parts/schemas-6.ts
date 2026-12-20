export const schemas6 = {
  PlanCreate: {
    type: "object",
    required: ["planned_on", "title", "exercises"],
    properties: {
      client_request_id: {
        type: "string",
        maxLength: 200,
        description: "Idempotency key. Retry with the same key returns the existing plan with 200.",
      },
      planned_on: {
        type: "string",
        format: "date",
      },
      title: {
        type: "string",
        minLength: 1,
        maxLength: 120,
      },
      notes: {
        type: ["string", "null"],
        maxLength: 2000,
      },
      exercises: {
        type: "array",
        minItems: 1,
        maxItems: 30,
        items: {
          type: "object",
          required: ["exercise_id", "sets"],
          properties: {
            exercise_id: {
              type: "string",
              description:
                "A global catalog id or the user's own exercise. Must be a strength or cardio exercise.",
            },
            notes: {
              type: ["string", "null"],
              maxLength: 2000,
            },
            superset: {
              type: ["integer", "null"],
              minimum: 1,
              maximum: 15,
              description:
                "Same number on 2 to 4 adjacent strength exercises: a superset. Cardio or more than 4 in a row is 400 at exercises.<n>.superset.",
            },
            warmup_sets: {
              type: "array",
              maxItems: 10,
              description:
                "Warm-up strength sets before the work sets, same shape as sets; rest_seconds defaults to 60. Never counted in statistics. Not allowed on cardio (400).",
              items: {
                type: "object",
                description:
                  "Strength target set: reps required, optional weight_kg and rest_seconds.",
              },
            },
            sets: {
              type: "array",
              minItems: 1,
              maxItems: 20,
              items: {
                type: "object",
                description:
                  "Strength: reps required, no interval fields. Cardio: duration_s required, reps 1 and weight_kg 0 or omitted. A mismatch is 400.",
                properties: {
                  reps: {
                    type: "integer",
                    minimum: 1,
                    maximum: 100,
                  },
                  weight_kg: {
                    type: ["number", "null"],
                    minimum: 0,
                    maximum: 500,
                  },
                  rest_seconds: {
                    type: "integer",
                    minimum: 0,
                    maximum: 900,
                    default: 120,
                  },
                  duration_s: {
                    type: "integer",
                    minimum: 1,
                    maximum: 36000,
                  },
                  distance_m: {
                    type: ["integer", "null"],
                    minimum: 0,
                    maximum: 100000,
                  },
                  level: {
                    type: ["integer", "null"],
                    minimum: 0,
                    maximum: 50,
                  },
                },
              },
            },
          },
        },
      },
    },
    additionalProperties: false,
  },
  PlanPatch: {
    type: "object",
    additionalProperties: false,
    properties: {
      planned_on: {
        type: "string",
        format: "date",
      },
      title: {
        type: "string",
        minLength: 1,
        maxLength: 120,
      },
      notes: {
        type: ["string", "null"],
        maxLength: 2000,
      },
      status: {
        type: "string",
        enum: ["planned", "done", "skipped"],
      },
      session_id: {
        type: ["string", "null"],
        description: "The user's own strength session that fulfilled this plan.",
      },
      swapped_exercise_ids: {
        type: "array",
        maxItems: 30,
        items: { type: "string" },
        description:
          "With status done (issue #276): exercises the workout swapped out. The program leaves their progression alone instead of counting a partial target as missed. Not stored.",
      },
      expected_updated_at: {
        type: "string",
        description:
          "Optimistic concurrency (ADR-042): the plan's updated_at that the client last read. A mismatch is 409 with details.reason stale.",
      },
      exercises: {
        type: "array",
        minItems: 1,
        maxItems: 30,
        description:
          "Replaces the plan's exercises before start (ADR-042). Needs status planned and no started_at; marks the plan edited. Origin and program number stay.",
        items: { $ref: "#/components/schemas/PlanCreate/properties/exercises/items" },
      },
    },
  },

  TrainingDay: {
    type: "object",
    required: [
      "performed_on",
      "sessions",
      "strength_sessions",
      "bike_sessions",
      "swim_sessions",
      "minutes",
      "distance_m",
      "level",
    ],
    properties: {
      performed_on: {
        type: "string",
        format: "date",
      },
      sessions: {
        type: "integer",
        description: "Counted sessions of every type on the day.",
      },
      strength_sessions: {
        type: "integer",
      },
      bike_sessions: {
        type: "integer",
      },
      swim_sessions: {
        type: "integer",
      },
      minutes: {
        type: "integer",
      },
      distance_m: {
        type: "integer",
      },
      level: {
        type: "integer",
        minimum: 0,
        maximum: 4,
        description: "Heat intensity: 0 rest, 1 to 3 that many sessions, 4 four or more.",
      },
    },
  },
  Milestone: {
    type: "object",
    required: ["id", "kind", "threshold", "value", "achieved"],
    properties: {
      id: {
        type: "string",
        description: 'Stable across responses, for example "sessions-100" or "streak-7".',
      },
      kind: {
        type: "string",
        enum: ["sessions", "streak"],
      },
      threshold: {
        type: "integer",
      },
      value: {
        type: "integer",
        description: "Total sessions or longest streak; the same for every step of one kind.",
      },
      achieved: {
        type: "boolean",
      },
    },
  },
  PlanEditing: {
    type: "object",
    required: [
      "version",
      "start",
      "cancel",
      "move",
      "edit_exercises",
      "series_preview",
      "series_apply",
      "week_scope",
      "revision",
    ],
    properties: {
      version: { const: 1 },
      start: { const: true },
      cancel: { const: true },
      move: { const: true },
      edit_exercises: { const: true },
      series_preview: { const: true },
      series_apply: { const: true },
      week_scope: { const: true, description: "Preview and apply accept week_start." },
      revision: { const: "updated_at" },
    },
  },
};
