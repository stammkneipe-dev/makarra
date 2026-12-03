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
};
