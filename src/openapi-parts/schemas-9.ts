import { schemas1 } from "./schemas-1";

const exercise = schemas1.Exercise;

// The steps are most of a catalog row's bytes; the rest is the Exercise contract as is.
const {
  instructions: _instructions,
  instructions_de: _instructionsDe,
  display_instructions: _displayInstructions,
  ...summaryProperties
} = exercise.properties;

const MUSCLE_IDS = [
  "chest",
  "back",
  "shoulders",
  "biceps",
  "triceps",
  "forearms",
  "quads",
  "hamstrings",
  "glutes",
  "calves",
  "abs",
];

export const schemas9 = {
  ExerciseSummary: {
    type: "object",
    description:
      "An Exercise without instructions, instructions_de and display_instructions (#127), from GET /api/exercises?fields=summary. GET /api/exercises/{id} has the steps.",
    required: exercise.required.filter((field) => field in summaryProperties),
    properties: summaryProperties,
  },
  Muscle: {
    type: "string",
    enum: MUSCLE_IDS,
    description: "Muscle group of the volume stats (ADR-011), in taxonomy order.",
  },
  ExerciseMuscle: {
    type: "object",
    required: ["muscle", "role"],
    properties: {
      muscle: { $ref: "#/components/schemas/Muscle" },
      role: { type: "string", enum: ["primary", "secondary"] },
    },
  },
  MuscleVolume: {
    type: "object",
    required: ["weeks", "summary"],
    properties: {
      weeks: {
        type: "array",
        description: "Oldest first; empty weeks stay in.",
        items: {
          type: "object",
          required: ["week_start", "week_end", "muscles", "unassigned_sets"],
          properties: {
            week_start: { type: "string", format: "date" },
            week_end: { type: "string", format: "date" },
            muscles: {
              type: "array",
              description: "Only muscles with sets, in taxonomy order. Skip unknown muscle ids.",
              items: {
                type: "object",
                required: ["muscle", "sets", "direct_sets", "tonnage_kg"],
                properties: {
                  muscle: { $ref: "#/components/schemas/Muscle" },
                  sets: {
                    type: "number",
                    description: "A set counts 1 for a primary muscle and 0.5 for a secondary one.",
                  },
                  direct_sets: { type: "integer", description: "Sets with the muscle as primary." },
                  tonnage_kg: {
                    type: "integer",
                    description: "reps * weight_kg over direct sets, whole kg.",
                  },
                },
              },
            },
            unassigned_sets: {
              type: "integer",
              description:
                "Sets of exercises without a muscle, such as custom ones with free text.",
            },
          },
        },
      },
      summary: {
        type: "array",
        description: "Every muscle in taxonomy order. Skip unknown muscle ids.",
        items: {
          type: "object",
          required: ["muscle", "current_sets", "average_sets", "weeks_averaged"],
          properties: {
            muscle: { $ref: "#/components/schemas/Muscle" },
            current_sets: { type: "number", description: "Sets of the current week, 1 decimal." },
            average_sets: {
              type: ["number", "null"],
              description:
                "Mean of the earlier weeks from the first week with strength sets, 1 decimal. Null without such weeks or when the mean rounds to 0.",
            },
            weeks_averaged: { type: "integer", minimum: 0 },
          },
        },
      },
    },
  },
  E1rmEstimate: {
    type: "object",
    description:
      "Best Epley estimate of one session, weight_kg * (1 + reps / 30) over sets of 1..12 reps above 0 kg; on a tie the lower set_number.",
    required: ["e1rm_kg", "set_number", "reps", "weight_kg"],
    properties: {
      e1rm_kg: { type: "number" },
      set_number: { type: "integer" },
      reps: { type: "integer" },
      weight_kg: { type: "number" },
    },
  },
};
