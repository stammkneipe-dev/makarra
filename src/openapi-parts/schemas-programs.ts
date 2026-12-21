// Programs (ADR Trainingspläne). Weights are kg; a dumbbell weight is per dumbbell.

import { exerciseDisplayNameProperty, exerciseEquipmentProperty } from "./exercise-locale";
import { catalogFields, estimatedMinutesField } from "./ready-workouts";

const nullableInt = { type: ["integer", "null"] };
const nullableString = { type: ["string", "null"] };
const ref = (name: string) => ({ $ref: "#/components/schemas/" + name });

const ruleCommon = {
  increment_kg: {
    type: "number",
    minimum: 0,
    maximum: 20,
    description: "Added on success. Per dumbbell for dumbbell exercises.",
  },
  deload_after: {
    type: "integer",
    minimum: 1,
    maximum: 10,
    description: "Missed sessions in a row before the weight drops.",
  },
  deload_percent: {
    type: "integer",
    minimum: 0,
    maximum: 50,
    description: "How far the weight drops, rounded down to the load step.",
  },
};

const ProgressionRule = {
  description:
    "none keeps targets. linear adds increment_kg when every set reaches the reps at the target weight. double raises reps up to rep_max, then adds increment_kg and goes back to rep_min. Unknown kinds may appear later.",
  oneOf: [
    {
      type: "object",
      required: ["kind"],
      additionalProperties: false,
      properties: { kind: { const: "none" } },
    },
    {
      type: "object",
      required: ["kind", "increment_kg", "deload_after", "deload_percent"],
      additionalProperties: false,
      properties: { kind: { const: "linear" }, ...ruleCommon },
    },
    {
      type: "object",
      required: ["kind", "rep_min", "rep_max", "increment_kg", "deload_after", "deload_percent"],
      additionalProperties: false,
      properties: {
        kind: { const: "double" },
        rep_min: { type: "integer", minimum: 1, maximum: 30 },
        rep_max: { type: "integer", minimum: 1, maximum: 30 },
        ...ruleCommon,
      },
    },
  ],
};

const warmupSets = {
  type: "array",
  maxItems: 10,
  description:
    "Warm-up targets. Plans copy them into warmup_sets unchanged; no progression rule or statistic reads them.",
  items: {
    type: "object",
    required: ["reps", "weight_kg", "rest_seconds"],
    properties: {
      reps: { type: "integer" },
      weight_kg: { type: ["number", "null"], description: "Per dumbbell for dumbbell exercises." },
      rest_seconds: { type: "integer" },
    },
  },
};

/** The targets an exercise has in a program and in a run. */
export const targetFields = {
  exercise_id: { type: "string" },
  exercise_name: { type: "string" },
  exercise_name_de: nullableString,
  ...exerciseDisplayNameProperty,
  sets: { type: "integer" },
  reps: { type: "integer" },
  rest_seconds: { type: "integer" },
  duration_s: nullableInt,
  distance_m: nullableInt,
  level: nullableInt,
  main: { type: "boolean", description: "A main lift; the summary reports its gain." },
  progression: ref("ProgressionRule"),
  warmup_sets: warmupSets,
};

const ProgramExercise = {
  type: "object",
  required: [...Object.keys(targetFields), "id", "position", "notes", "superset"],
  properties: {
    id: { type: "string" },
    position: { type: "integer" },
    ...targetFields,
    ...exerciseEquipmentProperty,
    suggested_weight_kg: {
      type: ["number", "null"],
      description:
        "Suggested starting load from a trainer template. Explicit start weights take precedence.",
    },
    notes: nullableString,
    superset: {
      type: ["integer", "null"],
      description:
        "Same number on adjacent entries of the workout: a superset of 2 to 4 strength exercises. Plans of a run copy it.",
    },
  },
};

const ProgramWorkout = {
  type: "object",
  required: ["id", "position", "title", "display_title", "exercises"],
  properties: {
    id: { type: "string" },
    position: { type: "integer" },
    title: { type: "string" },
    display_title: {
      type: "string",
      description:
        "The title in the language of the request (locale query, else Accept-Language). Falls back to title; own programs always show their own.",
    },
    ...estimatedMinutesField,
    exercises: { type: "array", items: ref("ProgramExercise") },
  },
};

const programFields = {
  title: { type: "string", minLength: 1, maxLength: 120 },
  description: { type: ["string", "null"], maxLength: 2000 },
  experience: { type: "string", enum: ["beginner", "intermediate"] },
  equipment: {
    type: "string",
    enum: ["gym", "dumbbells", "home"],
    description:
      "home is bodyweight only. New values may appear; skip programs with an unknown one.",
  },
  sessions_per_week: { type: "integer", minimum: 1, maximum: 7 },
  weeks: { type: "integer", minimum: 1, maximum: 26 },
  deload_week: { type: ["integer", "null"], minimum: 1, maximum: 26 },
  deload_load_percent: { type: "integer", minimum: 30, maximum: 100 },
};

const Program = {
  type: "object",
  description:
    "A multi-week program. builtin ones come from Makarra and cannot be changed. Session n is workout (n - 1) mod workouts; the program ends after weeks × sessions_per_week sessions.",
  required: [
    "id",
    "builtin",
    "client_request_id",
    ...Object.keys(programFields),
    "display_title",
    "display_description",
    "next_program_id",
    "workouts",
    "created_at",
    "updated_at",
  ],
  properties: {
    id: { type: "string" },
    builtin: { type: "boolean" },
    client_request_id: nullableString,
    ...programFields,
    display_title: {
      type: "string",
      description:
        "The title in the language of the request (locale query, else Accept-Language: en, de, es, pt, uk, ar). Falls back to title, which is German for built-in programs.",
    },
    display_description: {
      type: ["string", "null"],
      description: "The description in the language of the request; falls back to description.",
    },
    next_program_id: nullableString,
    ...catalogFields,
    workouts: { type: "array", items: ref("ProgramWorkout") },
    created_at: { type: "string", format: "date-time" },
    updated_at: { type: "string", format: "date-time" },
  },
};

const ProgramExerciseCreate = {
  type: "object",
  required: ["exercise_id", "sets"],
  additionalProperties: false,
  properties: {
    exercise_id: { type: "string" },
    sets: { type: "integer", minimum: 1, maximum: 20 },
    reps: {
      type: "integer",
      minimum: 1,
      maximum: 100,
      description: "Optional under double (rep_min) and for cardio.",
    },
    rest_seconds: { type: "integer", minimum: 0, maximum: 900, default: 120 },
    duration_s: {
      type: "integer",
      minimum: 1,
      maximum: 36_000,
      description: "Cardio interval or target hold of a time exercise, in seconds.",
    },
    distance_m: nullableInt,
    level: nullableInt,
    main: { type: "boolean", default: false },
    progression: {
      ...ref("ProgressionRule"),
      description: "Default: linear +5 kg for legs, else +2.5 kg; none for cardio.",
    },
    warmup_sets: {
      type: "array",
      maxItems: 10,
      description:
        "Warm-up targets, strength only; rest defaults to 60 s. Work sets alone drive progression.",
      items: {
        type: "object",
        required: ["reps"],
        additionalProperties: false,
        properties: {
          reps: { type: "integer", minimum: 1, maximum: 100 },
          weight_kg: { type: ["number", "null"], minimum: 0, maximum: 500 },
          rest_seconds: { type: "integer", minimum: 0, maximum: 900 },
        },
      },
    },
    superset: {
      type: ["integer", "null"],
      minimum: 1,
      maximum: 15,
      description:
        "Same number on 2 to 4 adjacent strength entries of the workout: a superset. Cardio or more than 4 in a row is 400.",
    },
    notes: nullableString,
  },
};

const ProgramWorkoutCreate = {
  type: "object",
  required: ["title"],
  additionalProperties: false,
  description:
    "Exactly one of template_id (copied now with its warm-ups, with default rules) and exercises.",
  properties: {
    title: { type: "string", minLength: 1, maxLength: 120 },
    template_id: { type: "string" },
    exercises: { type: "array", minItems: 1, maxItems: 20, items: ref("ProgramExerciseCreate") },
  },
};

const workouts = { type: "array", minItems: 1, maxItems: 7, items: ref("ProgramWorkoutCreate") };

export const schemasPrograms = {
  ProgressionRule,
  ProgramExercise,
  ProgramWorkout,
  Program,
  ProgramExerciseCreate,
  ProgramWorkoutCreate,
  ProgramCreate: {
    type: "object",
    required: ["title", "sessions_per_week", "weeks", "workouts"],
    additionalProperties: false,
    properties: {
      client_request_id: { type: "string", maxLength: 200 },
      ...programFields,
      workouts,
    },
  },
  ProgramPatch: {
    type: "object",
    additionalProperties: false,
    description:
      "Omitted fields stay. workouts replaces the list. Running programs keep their copy.",
    properties: { ...programFields, workouts },
  },
  ProgramList: {
    type: "object",
    required: ["programs"],
    properties: { programs: { type: "array", items: ref("Program") } },
  },
};
