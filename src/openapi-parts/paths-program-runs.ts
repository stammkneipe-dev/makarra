const bearer = [{ bearerAuth: [] }];

function json(description: string, ref: string) {
  return {
    description,
    content: { "application/json": { schema: { $ref: "#/components/schemas/" + ref } } },
  };
}

function body(ref: string, required = true) {
  return {
    required,
    content: { "application/json": { schema: { $ref: "#/components/schemas/" + ref } } },
  };
}

const idParameter = [{ name: "id", in: "path", required: true, schema: { type: "string" } }];

const errors = {
  "400": json("Validation", "Error"),
  "401": json("Unauthorized", "Error"),
  "404": json("Missing", "Error"),
};

export const pathsProgramRuns = {
  "/api/program-runs": {
    get: {
      summary: "The user's program runs, newest first",
      security: bearer,
      responses: { "200": json("Runs", "ProgramRunList"), "401": errors["401"] },
    },
    post: {
      summary: "Start a program; with weekdays it plans the next 7 days right away",
      description:
        "One active run per user. Another active run is 409 with details.reason active_run and details.id, unless replace is true, which ends it. Session n is workout (n - 1) mod workouts; a missed day only shifts the order.",
      security: bearer,
      requestBody: body("ProgramRunCreate"),
      responses: {
        "200": json("Idempotent replay; header X-Idempotent-Replay: true", "ProgramRun"),
        "201": json("Started", "ProgramRun"),
        ...errors,
        "409": json("Another run is active", "Error"),
      },
    },
  },
  "/api/program-runs/current": {
    get: {
      summary: "The active run, else a completed one not dismissed yet, else null",
      security: bearer,
      responses: { "200": json("Current run", "CurrentProgramRun"), "401": errors["401"] },
    },
  },
  "/api/program-runs/{id}": {
    parameters: idParameter,
    get: {
      summary: "Read a run with its next session and, once completed, its summary",
      security: bearer,
      responses: { "200": json("Run", "ProgramRun"), "401": errors["401"], "404": errors["404"] },
    },
    patch: {
      summary: "Change weekdays, progression, target weights; end or dismiss the run",
      security: bearer,
      requestBody: body("ProgramRunPatch"),
      responses: { "200": json("Updated", "ProgramRun"), ...errors },
    },
  },
  "/api/program-runs/{id}/next-plan": {
    parameters: idParameter,
    post: {
      summary: "The plan of the next session for planned_on (default today)",
      description:
        "200 with the run's open plan that day if there is one, else 201 with a new one; later open plans move one number on. Finish it with PATCH /api/plans/{id} status done.",
      security: bearer,
      requestBody: body("NextPlan", false),
      responses: {
        "200": json("Existing plan", "Plan"),
        "201": json("Created", "Plan"),
        ...errors,
        "409": json("The run is not active", "Error"),
      },
    },
  },
};

export const nextPlanSchema = {
  NextPlan: {
    type: "object",
    additionalProperties: false,
    properties: { planned_on: { type: "string", format: "date" } },
  },
};
