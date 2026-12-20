import {
  exerciseDisplayNameProperty,
  exerciseDisplayProperties,
  exerciseDisplayRequired,
  exerciseEquipmentProperty,
} from "./exercise-locale";

export const schemas1 = {
  Deleted: {
    type: "object",
    required: ["deleted", "id"],
    properties: {
      deleted: {
        const: true,
      },
      id: {
        type: "string",
      },
    },
  },
  User: {
    type: "object",
    required: ["id", "email", "created_at"],
    properties: {
      id: {
        type: "string",
      },
      email: {
        type: "string",
        format: "email",
      },
      created_at: {
        type: "string",
        format: "date-time",
      },
    },
  },
  Exercise: {
    type: "object",
    required: [
      "id",
      "user_id",
      "name",
      "muscle_group",
      "kind",
      "video_url",
      "name_de",
      "instructions",
      "instructions_de",
      "image_count",
      "created_at",
      "muscles",
      "equipment",
      "notes",
      "archived_at",
      "measure",
      ...exerciseDisplayRequired,
    ],
    properties: {
      id: {
        type: "string",
      },
      user_id: {
        type: ["string", "null"],
        description: "Null for global catalog rows, the owning user's id for custom ones.",
      },
      name: {
        type: "string",
      },
      muscle_group: {
        type: "string",
      },
      kind: {
        type: "string",
        enum: ["strength", "bike", "cardio"],
        description:
          "strength and cardio exercises go into strength sessions and plans; bike is a session of its own.",
      },
      video_url: {
        type: ["string", "null"],
      },
      name_de: {
        type: ["string", "null"],
        description: "German catalog name. Null for custom exercises; show name then.",
      },
      instructions: {
        type: "array",
        items: { type: "string" },
        description: "How-to steps in English, in order. Empty for custom exercises.",
      },
      instructions_de: {
        type: "array",
        items: { type: "string" },
        description: "The same steps in German, one per English step.",
      },
      ...exerciseDisplayProperties,
      image_count: {
        type: "integer",
        minimum: 0,
        description:
          "How-to images at https://images.makarra.stammkneipe.dev/{id}/{n}.jpg for n from 0 to image_count - 1. Start and end position.",
      },
      created_at: {
        type: "string",
        format: "date-time",
      },
      muscles: {
        type: "array",
        items: { $ref: "#/components/schemas/ExerciseMuscle" },
        description:
          "Worked muscle groups of strength exercises. Empty for cardio and bike exercises and for old own exercises without a muscle. New muscle ids may appear; skip unknown ones.",
      },
      equipment: {
        type: ["string", "null"],
        enum: [
          "barbell",
          "dumbbell",
          "kettlebell",
          "cable",
          "machine",
          "bodyweight",
          "band",
          "other",

          null,
        ],
        description:
          "Equipment of the exercise (ADR-013 addendum); null when the snapshot has none. New values may appear.",
      },
      notes: {
        type: ["string", "null"],
        description: "The user's note on an own exercise; null on catalog rows.",
      },
      archived_at: {
        type: ["string", "null"],
        format: "date-time",
        description:
          "Set on an archived own exercise: left out of GET /api/exercises by default, still valid by id.",
      },
      measure: {
        type: "string",
        enum: ["reps", "time"],
        description:
          "How a strength exercise counts a set. time (plank, side bridge): a set holds duration_s in seconds with reps 1 and an optional weight_kg. Cardio and bike are reps. Missing in old responses means reps.",
      },
    },
  },
  ExerciseSuggestion: {
    allOf: [
      { $ref: "#/components/schemas/Exercise" },
      {
        type: "object",
        required: ["shared_secondary", "last_used_on", "equipment_available"],
        properties: {
          shared_secondary: {
            type: "integer",
            minimum: 0,
            description:
              "Secondary muscles this exercise shares with the current one; higher ranks first.",
          },
          last_used_on: {
            type: ["string", "null"],
            format: "date",
            description:
              "Day of the user's latest session with this exercise, null when never trained.",
          },
          equipment_available: {
            type: "boolean",
            description:
              "Whether the active gym shows this exercise (equipment, allow list; ADR-038). False candidates still appear, ranked later; denied ones never appear. True when no gym or no equipment is saved.",
          },
        },
      },
    ],
  },
  Set: {
    type: "object",
    description:
      "On a cardio exercise a set is one interval: duration_s is set, reps is 1 and weight_kg 0. On a time exercise (measure time) duration_s is the time held, reps is 1, weight_kg optional (0 without).",
    required: [
      "id",
      "set_number",
      "reps",
      "weight_kg",
      "duration_s",
      "distance_m",
      "level",
      "warmup",
      "set_type",
      "rpe",
      "rir",
    ],
    properties: {
      id: {
        type: "string",
      },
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
        type: ["integer", "null"],
        description:
          "Cardio: length of the interval in seconds. Time exercise: seconds held. Null on rep sets.",
      },
      distance_m: {
        type: ["integer", "null"],
        description: "Cardio only, optional: distance in meters.",
      },
      level: {
        type: ["integer", "null"],
        description: "Cardio only, optional: machine level or resistance.",
      },
      warmup: {
        type: "boolean",
        description:
          "True for a warm-up strength set. Warm-ups sit in warmup_sets; no statistic counts them.",
      },
      set_type: {
        type: "string",
        enum: ["normal", "drop", "failure", "rest_pause"],
        description: "How the set was performed. New values may appear; treat unknown as normal.",
      },
      rpe: {
        type: ["number", "null"],
        minimum: 1,
        maximum: 10,
        description: "Rate of perceived exertion, 1 to 10 in half steps; null when not recorded.",
      },
      rir: {
        type: ["integer", "null"],
        minimum: 0,
        maximum: 10,
        description: "Reps in reserve, 0 to 10; null when not recorded.",
      },
    },
  },
  SessionExercise: {
    type: "object",
    required: [
      "id",
      "exercise_id",
      "exercise_name",
      "exercise_name_de",
      "exercise_display_name",
      "exercise_measure",
      "exercise_equipment",
      "position",
      "notes",
      "superset",
      "warmup_sets",
      "sets",
    ],
    properties: {
      id: { type: "string" },
      exercise_id: { type: "string" },
      exercise_name: { type: "string" },
      exercise_name_de: { type: ["string", "null"] },
      ...exerciseDisplayNameProperty,
      exercise_measure: {
        type: "string",
        enum: ["reps", "time"],
        description:
          "measure of the exercise: time means duration_s of a strength set is the hold in seconds. New values may appear; treat unknown as reps.",
      },
      ...exerciseEquipmentProperty,
      position: {
        type: "integer",
      },
      notes: {
        type: ["string", "null"],
      },
      superset: {
        type: ["integer", "null"],
        description:
          "Superset number (1-15) or null. Adjacent entries with the same number form one superset of 2 to 4 strength exercises, in position order; the app alternates their sets and rests after each round. A lone number or equal numbers apart read as plain exercises.",
      },
      warmup_sets: {
        type: "array",
        description:
          "Warm-up strength sets, before the work sets in set_number order. No statistic counts them.",
        items: {
          $ref: "#/components/schemas/Set",
        },
      },
      sets: {
        type: "array",
        description: "Work sets only. Warm-up sets are in warmup_sets; no statistic counts them.",
        items: {
          $ref: "#/components/schemas/Set",
        },
      },
    },
  },
};
