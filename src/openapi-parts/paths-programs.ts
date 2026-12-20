import { localeParameter } from "./exercise-locale";
import { availableParameter } from "./ready-workouts";

const bearer = [{ bearerAuth: [] }];

function json(description: string, ref: string) {
  return {
    description,
    content: { "application/json": { schema: { $ref: "#/components/schemas/" + ref } } },
  };
}

function body(ref: string) {
  return {
    required: true,
    content: { "application/json": { schema: { $ref: "#/components/schemas/" + ref } } },
  };
}

const idParameter = [{ name: "id", in: "path", required: true, schema: { type: "string" } }];

const errors = {
  "400": json("Validation", "Error"),
  "401": json("Unauthorized", "Error"),
  "404": json("Missing", "Error"),
};

const builtinConflict = json("A built-in program cannot be changed", "Error");

export const pathsPrograms = {
  "/api/programs": {
    get: {
      summary: "Built-in programs first, then the user's own, oldest first",
      security: bearer,
      parameters: [localeParameter, availableParameter],
      responses: {
        "200": json("Programs", "ProgramList"),
        "400": errors["400"],
        "401": errors["401"],
      },
    },
    post: {
      summary: "Create an own program from exercise lists or templates",
      description:
        "A template is copied now: order, set count, reps and rest of its first set, cardio targets. Rules default to linear +5 kg for legs, +2.5 kg otherwise, none for cardio. A repeated exercise takes the targets of its first entry. Dumbbell weights are per dumbbell.",
      security: bearer,
      requestBody: body("ProgramCreate"),
      responses: {
        "200": json("Idempotent replay; header X-Idempotent-Replay: true", "Program"),
        "201": json("Created", "Program"),
        ...errors,
        "409": json("A bike exercise", "Error"),
      },
    },
  },
  "/api/programs/{id}": {
    parameters: idParameter,
    get: {
      summary: "Read a built-in or own program",
      security: bearer,
      parameters: [localeParameter],
      responses: { "200": json("Program", "Program"), "401": errors["401"], "404": errors["404"] },
    },
    patch: {
      summary: "Update an own program; running programs keep their copy",
      security: bearer,
      requestBody: body("ProgramPatch"),
      responses: { "200": json("Updated", "Program"), ...errors, "409": builtinConflict },
    },
    delete: {
      summary: "Delete an own program; runs keep their copy and program_id becomes null",
      security: bearer,
      responses: {
        "200": json("Deleted", "Deleted"),
        "401": errors["401"],
        "404": errors["404"],
        "409": builtinConflict,
      },
    },
  },
};
