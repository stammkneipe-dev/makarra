import { exerciseDisplayNameProperty } from "./exercise-locale";

const liftSummary = {
  type: "object",
  required: ["weight_kg", "reps", "duration_s"],
  properties: {
    weight_kg: {
      type: "number",
    },
    reps: {
      type: "integer",
    },
    duration_s: {
      type: ["integer", "null"],
      description:
        "Time exercise: seconds held; the longest hold is the best set. Null on rep sets.",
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
      "exercise_display_name",
      "muscle_group",
      "last_performed_on",
      "last_best",
      "first_best_in_window",
      "sessions_in_window",
      "suggestion",
      "last_e1rm_kg",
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
      ...exerciseDisplayNameProperty,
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
      last_e1rm_kg: {
        type: ["number", "null"],
        description:
          "Best estimated one-rep max (Epley, kg) of the latest session; null without a set of 1..12 reps above 0 kg.",
      },
    },
  },
};
