const security = [{ cookieAuth: [] }];
const bearer = [{ bearerAuth: [] }];
const athlete = { name: "ownerId", in: "path", required: true, schema: { type: "string" } };

const responses = {
  "200": { description: "German HTML" },
  "302": { description: "Sign in" },
  "404": { description: "Missing or not shared" },
  "503": { description: "Identity service unavailable" },
};

const id = { name: "id", in: "path", required: true, schema: { type: "string" } };
const owner = { ...id, name: "ownerId" };

function form(summary: string, parameters: readonly object[] = []) {
  return {
    parameters,
    post: {
      summary,
      security,
      description: "Session cookie and same-origin Origin header required.",
      responses: {
        ...responses,
        "303": { description: "Return to dashboard" },
        "400": { description: "Invalid form" },
        "403": { description: "Wrong origin" },
      },
    },
  };
}

/** The JSON the essay editor reads back: a saved draft, its totals or a validation error. */
const json = {
  "200": { description: "JSON reply" },
  "201": { description: "Created" },
  "400": { description: "Invalid body (validation)" },
  "403": { description: "Wrong origin" },
  "404": { description: "Missing, foreign or not shared" },
  "409": { description: "Revision, recipe version or started conflict" },
  "503": { description: "Identity service unavailable" },
};

export const trainerPages = {
  "/trainer": {
    get: { summary: "Athletes, pending requests and outgoing grants", security, responses },
  },
  "/trainer/templates": {
    get: { summary: "Private trainer template library", security, responses },
    ...form("Save a private trainer template"),
  },
  "/trainer/templates/new": { get: { summary: "Create a program template", security, responses } },
  "/trainer/templates/{id}": {
    get: { summary: "Template and open links", security, responses },
    ...form("Edit a private trainer template", [id]),
  },
  "/trainer/templates/{id}/edit": {
    parameters: [id],
    get: { summary: "Template editor", security, responses },
  },
  "/trainer/templates/{id}/duplicate": form("Copy a template without sharing it", [id]),
  "/trainer/templates/{id}/share": form("Create a single-use link to a snapshot", [id]),
  "/trainer/templates/links/{id}/revoke": form("Withdraw a template link", [id]),
  "/trainer/import": form("Save a program copy without starting it or granting access"),
  "/trainer/{owner}": {
    parameters: [{ ...owner, name: "owner" }],
    get: { summary: "Shared athlete details", security, responses },
  },
  "/trainer/requests": form("Request selected resources"),
  "/trainer/withdraw/{id}": form("Withdraw request", [id]),
  "/trainer/incoming/{id}": form("Leave athlete", [id]),
  "/trainer/outgoing/{id}": form("Revoke trainer access", [id]),
  "/trainer/{ownerId}/plans": form("Create a strength plan", [owner]),
  "/trainer/{ownerId}/plans/{id}": form("Edit an authored plan", [owner, id]),
  "/trainer/{ownerId}/plans/{id}/delete": form("Delete an authored plan", [owner, id]),
  "/trainer/{ownerId}/endurance-plans": {
    parameters: [owner],
    post: {
      summary: "Create an endurance draft for an athlete",
      security,
      description: "Session cookie and same-origin Origin header; the plans grant is checked.",
      responses: json,
    },
  },
  "/trainer/{ownerId}/endurance-plans/preview": {
    parameters: [owner],
    post: {
      summary: "Compute the planned totals of a recipe without saving it",
      security,
      description: "The T1 summarizer is the only calculation; nothing is stored.",
      responses: json,
    },
  },
  "/trainer/{ownerId}/endurance-plans/{id}": {
    parameters: [owner, id],
    put: {
      summary: "Replace an authored, unstarted endurance draft",
      security,
      description: "Guarded by the revision the editor read.",
      responses: json,
    },
    delete: {
      summary: "Delete an authored, unstarted endurance draft",
      security,
      description: "The revision is a query parameter.",
      responses: json,
    },
  },
  "/share/request": form("Accept selected resources or decline a request"),
};

/** Trainer access to one athlete's endurance drafts over the API, behind the plans grant. */
export const enduranceTrainerApiPaths = {
  "/api/users/{ownerId}/endurance-plans": {
    parameters: [athlete],
    get: {
      summary: "List the trainer's endurance drafts for an athlete",
      description: "Only drafts this trainer authored; the athlete's own drafts stay out.",
      security: bearer,
      parameters: [
        { name: "from", in: "query", schema: { type: "string", format: "date" } },
        { name: "to", in: "query", schema: { type: "string", format: "date" } },
      ],
      responses: {
        "200": {
          description: "Authored drafts",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["endurance_plans"],
                properties: {
                  endurance_plans: {
                    type: "array",
                    items: { $ref: "#/components/schemas/EndurancePlan" },
                  },
                },
              },
            },
          },
        },
        "400": { description: "Invalid date query (validation)" },
        "401": { description: "Unauthorized" },
        "404": { description: "Missing, foreign, self, or no plans grant" },
        "503": { description: "Identity service unavailable (internal, retry)" },
      },
    },
    post: {
      summary: "Assign an endurance draft to an athlete",
      description:
        "The athlete owns the draft, the trainer is its author. Discipline and recipe_version come from recipe.",
      security: bearer,
      requestBody: {
        required: true,
        content: {
          "application/json": { schema: { $ref: "#/components/schemas/EndurancePlanCreate" } },
        },
      },
      responses: {
        "201": {
          description: "Created, with computed summary",
          content: {
            "application/json": {
              schema: { $ref: "#/components/schemas/EndurancePlanWithSummary" },
            },
          },
        },
        "400": { description: "Invalid envelope, recipe, or resolvable steps (validation)" },
        "401": { description: "Unauthorized" },
        "404": { description: "Missing, foreign, self, or no plans grant" },
        "409": { description: "Revision, recipe version or request id conflict" },
        "503": { description: "Identity service unavailable (internal, retry)" },
      },
    },
  },
  "/api/users/{ownerId}/endurance-plans/{id}": {
    parameters: [athlete, id],
    get: {
      summary: "Read one authored endurance draft",
      description:
        "404 for a foreign or missing id; 409 for a stored recipe version this Worker does not know.",
      security: bearer,
      responses: {
        "200": {
          description: "Draft, with computed summary",
          content: {
            "application/json": {
              schema: { $ref: "#/components/schemas/EndurancePlanWithSummary" },
            },
          },
        },
        "401": { description: "Unauthorized" },
        "404": { description: "Missing, foreign, self, or no plans grant" },
        "409": { description: "Unsupported stored recipe version (unsupported_recipe_version)" },
        "503": { description: "Identity service unavailable (internal, retry)" },
      },
    },
    put: {
      summary: "Replace an authored, unstarted endurance draft",
      description:
        "Full replacement, guarded atomically by id, athlete, author, revision and started_at. A started draft answers 409 started.",
      security: bearer,
      requestBody: {
        required: true,
        content: {
          "application/json": { schema: { $ref: "#/components/schemas/EndurancePlanUpdate" } },
        },
      },
      responses: {
        "200": {
          description: "Replaced, with computed summary",
          content: {
            "application/json": {
              schema: { $ref: "#/components/schemas/EndurancePlanWithSummary" },
            },
          },
        },
        "400": { description: "Invalid envelope, recipe, or resolvable steps (validation)" },
        "401": { description: "Unauthorized" },
        "404": { description: "Missing, foreign, self, or no plans grant" },
        "409": { description: "Revision, recipe version or started conflict" },
        "503": { description: "Identity service unavailable (internal, retry)" },
      },
    },
    delete: {
      summary: "Delete an authored, unstarted endurance draft",
      description:
        "The positive revision is checked in the same statement as athlete, author and started_at.",
      security: bearer,
      parameters: [
        { name: "revision", in: "query", required: true, schema: { type: "integer", minimum: 1 } },
      ],
      responses: {
        "200": { description: "Deleted" },
        "400": { description: "Missing or invalid revision (validation)" },
        "401": { description: "Unauthorized" },
        "404": { description: "Missing, foreign, self, or no plans grant" },
        "409": { description: "Revision, recipe version or started conflict" },
        "503": { description: "Identity service unavailable (internal, retry)" },
      },
    },
  },
};
