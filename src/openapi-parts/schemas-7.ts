const liftSummary = {
  type: "object",
  required: ["weight_kg", "reps"],
  properties: {
    weight_kg: {
      type: "number",
    },
    reps: {
      type: "integer",
    },
  },
};

export const schemas7 = {
  ExerciseProgress: {
    type: "object",
    required: [
      "exercise_id",
      "exercise_name",
      "exercise_name_de",
      "muscle_group",
      "last_performed_on",
      "last_best",
      "first_best_in_window",
      "sessions_in_window",
      "suggestion",
    ],
    properties: {
      exercise_id: {
        type: "string",
      },
      exercise_name: {
        type: "string",
      },
      exercise_name_de: {
        type: ["string", "null"],
      },
      muscle_group: {
        type: "string",
      },
      last_performed_on: {
        type: "string",
        format: "date",
      },
      last_best: {
        ...liftSummary,
        description:
          "Heaviest set of the latest session in the window; on equal weight the one with more reps.",
      },
      first_best_in_window: {
        description: "Heaviest set of the earliest session in the window. Null with one session.",
        oneOf: [liftSummary, { type: "null" }],
      },
      sessions_in_window: {
        type: "integer",
        minimum: 1,
      },
      suggestion: {
        $ref: "#/components/schemas/Progression",
      },
    },
  },
};
