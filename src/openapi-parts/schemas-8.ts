import { exerciseDisplayNameProperty } from "./exercise-locale";

const weekdays = {
  type: "array",
  maxItems: 7,
  items: { type: "integer", minimum: 1, maximum: 7 },
  description:
    "ISO weekdays, 1 = Monday. The API sorts and dedupes them. Empty means the template is no routine.",
};

const weights = {
  type: "string",
  enum: ["progressive", "fixed"],
  description:
    "progressive: each routine plan takes the heaviest weight of the last strength session with the exercise, with the template's reps. fixed: the template's weights. Cardio sets always keep the template's duration and level.",
};

const setCreate = {
  type: "object",
  additionalProperties: false,
  description:
    "Strength: reps required, no interval fields. Time exercise (measure time): duration_s required, reps 1 or omitted, weight_kg optional, no distance_m or level; reps without duration_s read as seconds. Cardio: duration_s required, reps 1 and weight_kg 0 or omitted. A mismatch is 400.",
  properties: {
    reps: { type: "integer", minimum: 1, maximum: 100 },
    weight_kg: { type: ["number", "null"], minimum: 0, maximum: 500 },
    rest_seconds: { type: "integer", minimum: 0, maximum: 900, default: 120 },
    duration_s: { type: "integer", minimum: 1, maximum: 36000 },
    distance_m: { type: ["integer", "null"], minimum: 0, maximum: 100000 },
    level: { type: ["integer", "null"], minimum: 0, maximum: 50 },
  },
};

const exercises = {
  type: "array",
  minItems: 1,
  maxItems: 30,
  description:
    "Strength and cardio exercises, checked like PlanCreate.exercises. A bike exercise is 409.",
  items: {
    type: "object",
    required: ["exercise_id", "sets"],
    additionalProperties: false,
    properties: {
      exercise_id: { type: "string" },
      notes: { type: ["string", "null"], maxLength: 2000 },
      superset: {
        type: ["integer", "null"],
        minimum: 1,
        maximum: 15,
        description:
          "Same number on 2 to 4 adjacent strength exercises: a superset. On PATCH, when no exercise has this key or warmup_sets, stored numbers are kept per exercise; null clears.",
      },
      warmup_sets: {
        type: "array",
        maxItems: 10,
        description:
          "Warm-up strength sets before the work sets; rest_seconds defaults to 60. Not allowed on cardio (400). On PATCH, when no exercise has this key, stored warm-ups are kept per exercise; [] clears them.",
        items: setCreate,
      },
      sets: {
        type: "array",
        minItems: 1,
        maxItems: 20,
        items: setCreate,
      },
    },
  },
};

const title = { type: "string", minLength: 1, maxLength: 120 };

const notes = { type: ["string", "null"], maxLength: 2000 };

export const schemas8 = {
  TemplateSet: {
    type: "object",
    description:
      "Like PlanSet. On a cardio exercise a set is one interval: duration_s is set, reps 1 and weight_kg null. On a time exercise duration_s is the target hold.",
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
      id: { type: "string" },
      set_number: { type: "integer" },
      reps: { type: "integer" },
      weight_kg: { type: ["number", "null"] },
      rest_seconds: { type: "integer" },
      duration_s: { type: ["integer", "null"] },
      distance_m: { type: ["integer", "null"] },
      level: { type: ["integer", "null"] },
      warmup: { type: "boolean", description: "True for a warm-up strength set." },
    },
  },
  TemplateExercise: {
    type: "object",
    required: [
      "id",
      "exercise_id",
      "exercise_name",
      "exercise_name_de",
      "exercise_display_name",
      "exercise_measure",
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
      position: { type: "integer" },
      notes: { type: ["string", "null"] },
      superset: {
        type: ["integer", "null"],
        description:
          "Superset number (1-15) or null. Adjacent entries with the same number form one superset of 2 to 4 strength exercises, in position order; the app alternates their sets and rests after each round. A lone number or equal numbers apart read as plain exercises.",
      },
      warmup_sets: {
        type: "array",
        description: "Warm-up strength sets; no statistic counts them.",
        items: { $ref: "#/components/schemas/TemplateSet" },
      },
      sets: {
        type: "array",
        description: "Work sets only.",
        items: { $ref: "#/components/schemas/TemplateSet" },
      },
    },
  },
  Template: {
    type: "object",
    description:
      "A reusable workout without a date. With weekdays and not paused it is a routine: a daily cron at 03:00 UTC, and every create or patch, plans today and the next six Berlin days. Each routine plan has client_request_id routine:{template_id}:{date}, the template title, and notes Routine. A day is planned once; a deleted routine plan does not come back.",
    required: [
      "id",
      "client_request_id",
      "title",
      "notes",
      "weekdays",
      "weights",
      "paused",
      "exercises",
      "created_at",
      "updated_at",
    ],
    properties: {
      id: { type: "string" },
      client_request_id: { type: ["string", "null"] },
      title: { type: "string" },
      notes: { type: ["string", "null"] },
      weekdays,
      weights,
      paused: { type: "boolean" },
      exercises: { type: "array", items: { $ref: "#/components/schemas/TemplateExercise" } },
      created_at: { type: "string", format: "date-time" },
      updated_at: { type: "string", format: "date-time" },
    },
  },
  TemplateCreate: {
    type: "object",
    required: ["title", "exercises"],
    additionalProperties: false,
    properties: {
      client_request_id: {
        type: "string",
        maxLength: 200,
        description:
          "Idempotency key. Retry with the same key returns the existing template with 200.",
      },
      title,
      notes,
      weekdays: { ...weekdays, default: [] },
      weights: { ...weights, default: "progressive" },
      paused: { type: "boolean", default: false },
      exercises,
    },
  },
  TemplatePatch: {
    type: "object",
    additionalProperties: false,
    description:
      "Omitted fields stay. exercises replaces the whole list. Plans a routine already created stay as they are.",
    properties: { title, notes, weekdays, weights, paused: { type: "boolean" }, exercises },
  },
  TemplateFromSession: {
    type: "object",
    required: ["title"],
    additionalProperties: false,
    properties: { title },
  },
};
