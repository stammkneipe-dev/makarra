// Home workouts, ready workouts and categories (ADR-037).

import { WORKOUT_CATEGORIES } from "../domain/workout-catalog";
import { EXERCISE_EQUIPMENT } from "../domain/own-exercise";
import { exerciseDisplayNameProperty, localeParameter } from "./exercise-locale";

const bearer = [{ bearerAuth: [] }];
const ref = (name: string) => ({ $ref: "#/components/schemas/" + name });

function json(description: string, name: string) {
  return { description, content: { "application/json": { schema: ref(name) } } };
}

const nullableString = { type: ["string", "null"] };

/** Added to Program; none is required, so older clients and fixtures keep decoding. */
export const catalogFields = {
  categories: {
    type: "array",
    items: { type: "string", examples: [...WORKOUT_CATEGORIES] },
    description:
      "Category ids; the first is the section to show the item in. Programs carry [equipment]. Known ids: gym, dumbbells, home, full_body, upper_body, lower_body, core, mobility. New ids may appear; ignore unknown ones. Apps own the labels.",
  },
  requires: {
    type: "array",
    items: { type: "string", enum: [...EXERCISE_EQUIPMENT] },
    description:
      "Equipment the exercises need beyond bodyweight, canonical order. [] is bodyweight only. An exercise without known equipment counts as other.",
  },
};

export const estimatedMinutesField = {
  estimated_minutes: {
    type: "integer",
    minimum: 5,
    description:
      "Rough length: per set the work (duration_s, else 3 s a rep) and rest, plus 30 s per exercise, rounded to 5 minutes.",
  },
};

export const availableParameter = {
  name: "available",
  in: "query",
  required: false,
  schema: { type: "string", examples: ["", "band,kettlebell", "dumbbell"] },
  description:
    "Comma-separated equipment the user has (catalog vocabulary). Only items whose requires fit are listed. Bodyweight is always available; an empty value means bodyweight only. Without the parameter everything is listed.",
};

const ReadyWorkoutExercise = {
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
    "sets",
    "reps",
    "rest_seconds",
    "duration_s",
  ],
  properties: {
    id: { type: "string" },
    exercise_id: { type: "string" },
    exercise_name: { type: "string" },
    exercise_name_de: nullableString,
    ...exerciseDisplayNameProperty,
    exercise_measure: { type: "string", enum: ["reps", "time"] },
    exercise_equipment: { type: ["string", "null"], enum: [...EXERCISE_EQUIPMENT, null] },
    position: { type: "integer" },
    sets: { type: "integer" },
    reps: { type: "integer", description: "1 on a time exercise." },
    rest_seconds: { type: "integer" },
    duration_s: { type: ["integer", "null"], description: "Hold in seconds of a time exercise." },
  },
};

const ReadyWorkout = {
  type: "object",
  description:
    "A built-in single workout to start directly. Start it as a plan: POST /api/ready-workouts/{id}/plan, or POST /api/plans with its exercises.",
  required: [
    "id",
    "title",
    "description",
    "display_title",
    "display_description",
    "categories",
    "requires",
    "estimated_minutes",
    "exercises",
  ],
  properties: {
    id: { type: "string" },
    title: { type: "string", description: "German." },
    description: nullableString,
    display_title: {
      type: "string",
      description: "In the request's language; falls back to title.",
    },
    display_description: nullableString,
    ...catalogFields,
    ...estimatedMinutesField,
    exercises: { type: "array", items: ref("ReadyWorkoutExercise") },
  },
};

export const readyWorkoutSchemas = {
  ReadyWorkoutExercise,
  ReadyWorkout,
  ReadyWorkoutList: {
    type: "object",
    required: ["ready_workouts"],
    properties: { ready_workouts: { type: "array", items: ref("ReadyWorkout") } },
  },
  ReadyWorkoutPlanCreate: {
    type: "object",
    required: ["planned_on"],
    additionalProperties: false,
    properties: {
      planned_on: { type: "string", format: "date" },
      client_request_id: { type: "string", maxLength: 200 },
    },
  },
};

const errors = {
  "400": json("Validation", "Error"),
  "401": json("Unauthorized", "Error"),
  "404": json("Missing", "Error"),
};

export const readyWorkoutPaths = {
  "/api/ready-workouts": {
    get: {
      summary: "Built-in single workouts, by position",
      security: bearer,
      parameters: [
        localeParameter,
        availableParameter,
        {
          name: "gym",
          in: "query",
          required: false,
          schema: { type: "string", enum: ["all", "active"], default: "all" },
          description:
            "active: only workouts whose every exercise the active gym can do; a denied exercise drops the workout (ADR-038).",
        },
      ],
      responses: {
        "200": json("Ready workouts", "ReadyWorkoutList"),
        "400": errors["400"],
        "401": errors["401"],
      },
    },
  },
  "/api/ready-workouts/{id}": {
    parameters: [{ name: "id", in: "path", required: true, schema: { type: "string" } }],
    get: {
      summary: "Read a ready workout",
      security: bearer,
      parameters: [localeParameter],
      responses: {
        "200": json("Ready workout", "ReadyWorkout"),
        "401": errors["401"],
        "404": errors["404"],
      },
    },
  },
  "/api/ready-workouts/{id}/plan": {
    parameters: [{ name: "id", in: "path", required: true, schema: { type: "string" } }],
    post: {
      summary: "Plan a ready workout on a day as a normal plan",
      description:
        "Copies the targets now; the plan is a normal plan from then on. Title is display_title in the request's language.",
      security: bearer,
      parameters: [localeParameter],
      requestBody: {
        required: true,
        content: { "application/json": { schema: ref("ReadyWorkoutPlanCreate") } },
      },
      responses: {
        "200": json("Idempotent replay; header X-Idempotent-Replay: true", "Plan"),
        "201": json("Created", "Plan"),
        ...errors,
      },
    },
  },
};
