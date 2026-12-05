// Program runs (ADR Trainingspläne). Weights are kg; a dumbbell weight is per dumbbell.
import { targetFields } from "./schemas-programs";
import { exerciseDisplayNameProperty } from "./exercise-locale";

const nullableNumber = { type: ["number", "null"] };
const nullableString = { type: ["string", "null"] };
const ref = (name: string) => ({ $ref: "#/components/schemas/" + name });

const weekdays = {
  type: "array",
  maxItems: 7,
  items: { type: "integer", minimum: 1, maximum: 7 },
  description:
    "ISO weekdays, 1 is Monday. Plans for these days appear 7 days ahead (Europe/Berlin).",
};

const weightEntry = {
  type: "object",
  required: ["exercise_id", "weight_kg"],
  additionalProperties: false,
  properties: {
    exercise_id: { type: "string" },
    weight_kg: {
      ...nullableNumber,
      minimum: 0,
      maximum: 500,
      description: "Per dumbbell for dumbbell exercises.",
    },
  },
};

const runState = {
  start_weight_kg: nullableNumber,
  weight_kg: {
    ...nullableNumber,
    description: "Current target; null until the first session sets it.",
  },
  last_lifted_kg: nullableNumber,
  fail_streak: { type: "integer" },
};

const ProgramRunExercise = {
  type: "object",
  required: [...Object.keys(targetFields), ...Object.keys(runState)],
  properties: { ...targetFields, ...runState },
};

const NextProgramWorkout = {
  type: ["object", "null"],
  required: ["number", "week", "workout_title", "deload", "plan_id", "planned_on"],
  properties: {
    number: { type: "integer" },
    week: { type: "integer" },
    workout_title: { type: "string" },
    deload: { type: "boolean" },
    plan_id: {
      ...nullableString,
      description: "The open plan from today on that carries this number.",
    },
    planned_on: { type: ["string", "null"], format: "date" },
  },
};

const lift = {
  type: "object",
  required: [
    "exercise_id",
    "exercise_name",
    "exercise_name_de",
    "exercise_display_name",
    "start_weight_kg",
    "last_lifted_kg",
    "gained_kg",
  ],
  properties: {
    exercise_id: { type: "string" },
    exercise_name: { type: "string" },
    exercise_name_de: nullableString,
    ...exerciseDisplayNameProperty,
    start_weight_kg: nullableNumber,
    last_lifted_kg: nullableNumber,
    gained_kg: nullableNumber,
  },
};

const ProgramSummary = {
  type: ["object", "null"],
  description: "Set once status is completed.",
  required: ["sessions_done", "volume_kg", "lifts"],
  properties: {
    sessions_done: { type: "integer" },
    volume_kg: { type: "number" },
    lifts: { type: "array", items: lift },
  },
};

const runFields = {
  id: { type: "string" },
  client_request_id: nullableString,
  program_id: nullableString,
  title: { type: "string" },
  status: { type: "string", enum: ["active", "completed", "ended"] },
  weekdays,
  progressive: { type: "boolean" },
  sessions_per_week: { type: "integer" },
  weeks: { type: "integer" },
  deload_week: { type: ["integer", "null"] },
  sessions_done: { type: "integer" },
  sessions_total: { type: "integer" },
  started_on: { type: "string", format: "date" },
  finished_on: { type: ["string", "null"], format: "date" },
  next: ref("NextProgramWorkout"),
  workouts: {
    type: "array",
    items: {
      type: "object",
      required: ["title", "exercise_ids", "supersets"],
      properties: {
        title: { type: "string" },
        exercise_ids: { type: "array", items: { type: "string" } },
        supersets: {
          type: "array",
          description: "Superset number of each exercise_ids entry, null outside a group.",
          items: { type: ["integer", "null"] },
        },
      },
    },
  },
  exercises: { type: "array", items: ref("ProgramRunExercise") },
  summary: ref("ProgramSummary"),
  created_at: { type: "string", format: "date-time" },
  updated_at: { type: "string", format: "date-time" },
};

export const schemasProgramRuns = {
  ProgramRunExercise,
  NextProgramWorkout,
  ProgramSummary,
  ProgramRun: {
    type: "object",
    description:
      "A started program with its own copy of workouts, targets, and rules. A plan with this program_run_id going to done counts as the next session.",
    required: Object.keys(runFields),
    properties: runFields,
  },
  ProgramRunCreate: {
    type: "object",
    additionalProperties: false,
    description: "Exactly one of program_id and repeat_of.",
    properties: {
      client_request_id: { type: "string", maxLength: 200 },
      program_id: { type: "string" },
      repeat_of: {
        type: "string",
        description: "An own run: same copy, its end weights as start weights.",
      },
      weekdays,
      progressive: { type: "boolean", default: true },
      start_weights: {
        type: "array",
        items: weightEntry,
        description: "Else the heaviest set of the last session with the exercise, else empty.",
      },
      replace: { type: "boolean", default: false, description: "End the running program first." },
    },
  },
  ProgramRunPatch: {
    type: "object",
    additionalProperties: false,
    properties: {
      weekdays: { ...weekdays, description: "Re-plans from tomorrow; today's plan stays." },
      progressive: { type: "boolean" },
      status: { const: "ended", description: "Ends the run and deletes its open plans." },
      dismissed: { const: true, description: "Closes a completed run's summary." },
      exercises: { type: "array", items: weightEntry, description: "Sets current target weights." },
    },
  },
  ProgramRunList: {
    type: "object",
    required: ["runs"],
    properties: { runs: { type: "array", items: ref("ProgramRun") } },
  },
  CurrentProgramRun: {
    type: "object",
    required: ["run"],
    properties: { run: { oneOf: [ref("ProgramRun"), { type: "null" }] } },
  },
};
