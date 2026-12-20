import { exerciseDisplayNameProperty, exerciseEquipmentProperty } from "./exercise-locale";

export const schemas5 = {
  WeekStat: {
    type: "object",
    required: ["week_start", "week_end", "strength_sessions", "bike_sessions", "met_target"],
    properties: {
      week_start: {
        type: "string",
        format: "date",
      },
      week_end: {
        type: "string",
        format: "date",
      },
      strength_sessions: {
        type: "integer",
      },
      bike_sessions: {
        type: "integer",
      },
      swim_sessions: {
        type: "integer",
        description: "Swims of the week; they do not count toward the strength target.",
      },
      swim_minutes: {
        type: "integer",
      },
      swim_distance_m: {
        type: "integer",
        description: "Sum of distance_m of the week's swims; a swim without distance adds 0.",
      },
      met_target: {
        type: "boolean",
      },
    },
  },
  TrendPoint: {
    type: "object",
    required: ["id", "measured_on", "weight_kg", "notes"],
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
    },
  },
  PlanSet: {
    type: "object",
    description:
      "On a cardio exercise a target set is one interval: duration_s is set, reps is 1 and weight_kg null. On a time exercise duration_s is the target hold, reps 1, weight_kg optional.",
    required: [
      "id",
      "set_number",
      "reps",
      "weight_kg",
      "rest_seconds",
      "duration_s",
      "distance_m",
      "level",
      "warmup",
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
        type: ["number", "null"],
      },
      rest_seconds: {
        type: "integer",
        description:
          "Rest after this set; the app starts a timer with it. Default 120, 60 on a warm-up set.",
      },
      duration_s: {
        type: ["integer", "null"],
        description:
          "Cardio: length of the interval in seconds. Time exercise: target hold in seconds. Null on rep sets.",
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
    },
  },
  PlanExercise: {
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
      id: {
        type: "string",
      },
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
          $ref: "#/components/schemas/PlanSet",
        },
      },
      sets: {
        type: "array",
        description: "Work sets only. Warm-up sets are in warmup_sets; no statistic counts them.",
        items: {
          $ref: "#/components/schemas/PlanSet",
        },
      },
    },
  },
  Plan: {
    type: "object",
    required: [
      "id",
      "client_request_id",
      "planned_on",
      "title",
      "notes",
      "status",
      "session_id",
      "exercises",
      "created_at",
      "updated_at",
    ],
    properties: {
      created_by_user_id: { type: "string" },
      created_by_name: { type: ["string", "null"] },
      id: {
        type: "string",
      },
      client_request_id: {
        type: ["string", "null"],
      },
      planned_on: {
        type: "string",
        format: "date",
      },
      title: {
        type: "string",
      },
      notes: {
        type: ["string", "null"],
      },
      status: {
        type: "string",
        enum: ["planned", "done", "skipped"],
      },
      session_id: {
        type: ["string", "null"],
      },
      exercises: {
        type: "array",
        items: {
          $ref: "#/components/schemas/PlanExercise",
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
      program_run_id: {
        type: ["string", "null"],
        description: "The program run that planned it; null outside a program.",
      },
      program_session: {
        type: ["integer", "null"],
        description: "The program session number this plan carries; null outside a program.",
      },
      origin: { $ref: "#/components/schemas/PlanOrigin" },
      started_at: {
        type: ["string", "null"],
        format: "date-time",
        description:
          "Set by POST /api/plans/{id}/start. A started unit refuses move, exercise edit and delete. Optional for old Workers.",
      },
      cancelled_at: { type: ["string", "null"], format: "date-time" },
      edited_at: {
        type: ["string", "null"],
        format: "date-time",
        description: "The plan was moved or its exercises were edited; series alignment keeps it.",
      },
    },
    description:
      "A training plan a coach agent writes ahead of time. The app works through it and links the finished strength session.",
  },
  PlanOrigin: {
    description:
      "Where a plan came from (ADR-042). origin_on is the series slot and stays when planned_on moves; a permanent weekday change rewrites it.",
    oneOf: [
      {
        type: "object",
        required: ["kind", "origin_on", "origin_weekday", "moved"],
        properties: {
          kind: { const: "manual" },
          origin_on: { type: "string", format: "date" },
          origin_weekday: { type: "integer", minimum: 1, maximum: 7 },
          moved: { type: "boolean" },
        },
      },
      {
        type: "object",
        required: ["kind", "template_id", "origin_on", "origin_weekday", "moved"],
        properties: {
          kind: { const: "routine" },
          template_id: { type: "string" },
          origin_on: { type: "string", format: "date" },
          origin_weekday: { type: "integer", minimum: 1, maximum: 7 },
          moved: { type: "boolean" },
        },
      },
      {
        type: "object",
        required: ["kind", "program_run_id", "origin_on", "origin_weekday", "moved"],
        properties: {
          kind: { const: "program" },
          program_run_id: { type: "string" },
          origin_on: { type: "string", format: "date" },
          origin_weekday: { type: "integer", minimum: 1, maximum: 7 },
          moved: { type: "boolean" },
        },
      },
    ],
  },
};
