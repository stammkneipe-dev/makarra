const error = (description: string) => ({
  description,
  content: { "application/json": { schema: { $ref: "#/components/schemas/Error" } } },
});

const unauthorized = error("Unauthorized");

const jsonBody = (ref: string) => ({
  required: true,
  content: { "application/json": { schema: { $ref: "#/components/schemas/" + ref } } },
});

const jsonResponse = (description: string, ref: string) => ({
  description,
  content: { "application/json": { schema: { $ref: "#/components/schemas/" + ref } } },
});

const idParameter = {
  name: "id",
  in: "path",
  required: true,
  schema: { type: "string" },
};

const revisionParameter = {
  name: "revision",
  in: "query",
  required: true,
  description: "The revision the client read; a stale value answers 409 with the current one.",
  schema: { type: "integer", minimum: 1 },
};

type TargetVariant = Readonly<{ kind: string; field: string; max: number }>;

const targetVariants: readonly TargetVariant[] = [
  { kind: "pace_km", field: "seconds", max: 3600 },
  { kind: "pace_100m", field: "seconds", max: 3600 },
  { kind: "ftp_pct", field: "value", max: 300 },
  { kind: "hr_zone", field: "value", max: 5 },
  { kind: "rpe", field: "value", max: 10 },
];

const target = {
  oneOf: targetVariants.map((variant) => ({
    type: "object",
    additionalProperties: false,
    required: ["kind", variant.field],
    properties: {
      kind: { type: "string", enum: [variant.kind] },
      [variant.field]: { type: "integer", minimum: 1, maximum: variant.max },
    },
  })),
};

export const endurancePlanSchemas = {
  EnduranceRecipe: {
    type: "object",
    description:
      "A version 1 endurance recipe. The T1 schema enforces the ordering and pace rules; this contract describes the structure.",
    required: ["version", "discipline", "blocks"],
    properties: {
      version: { type: "integer", enum: [1] },
      discipline: { type: "string", enum: ["run", "bike", "swim"] },
      pool_length_m: {
        type: "integer",
        minimum: 10,
        maximum: 100,
        description: "Swim only.",
      },
      blocks: {
        type: "array",
        minItems: 1,
        maxItems: 30,
        items: {
          type: "object",
          additionalProperties: false,
          required: ["repeat", "steps"],
          properties: {
            repeat: { type: "integer", minimum: 1, maximum: 30 },
            steps: {
              type: "array",
              minItems: 1,
              maxItems: 2,
              items: {
                type: "object",
                additionalProperties: false,
                required: ["role"],
                properties: {
                  role: {
                    type: "string",
                    enum: ["warmup", "work", "recovery", "cooldown"],
                  },
                  duration_s: { type: "integer", minimum: 1, maximum: 36000 },
                  distance_m: { type: "integer", minimum: 1, maximum: 100000 },
                  recovery_kind: { type: "string", enum: ["stationary", "active"] },
                  send_off_s: { type: "integer", minimum: 1, maximum: 36000 },
                  target,
                },
              },
            },
          },
        },
      },
    },
  },
  EnduranceSummary: {
    type: "object",
    description: "Computed by the T1 summarizer; never stored.",
    required: ["warmup_s", "work_s", "recovery_s", "cooldown_s", "total_s", "work_m", "total_m"],
    properties: {
      warmup_s: { type: "integer" },
      work_s: { type: "integer" },
      recovery_s: { type: "integer" },
      cooldown_s: { type: "integer" },
      total_s: { type: "integer" },
      work_m: { type: ["integer", "null"] },
      total_m: { type: ["integer", "null"] },
    },
  },
  EndurancePlan: {
    type: "object",
    required: [
      "id",
      "planned_on",
      "title",
      "notes",
      "discipline",
      "recipe_version",
      "recipe",
      "revision",
      "created_at",
      "updated_at",
    ],
    properties: {
      id: { type: "string" },
      planned_on: { type: "string", format: "date" },
      title: { type: "string" },
      notes: { type: ["string", "null"] },
      discipline: {
        type: "string",
        enum: ["run", "bike", "swim"],
        description: "Derived from recipe, never stored from the request.",
      },
      recipe_version: { type: "integer", description: "Derived from recipe." },
      recipe: { $ref: "#/components/schemas/EnduranceRecipe" },
      revision: { type: "integer", minimum: 1 },
      created_at: { type: "string", format: "date-time" },
      updated_at: { type: "string", format: "date-time" },
    },
  },
  EndurancePlanWithSummary: {
    allOf: [
      { $ref: "#/components/schemas/EndurancePlan" },
      {
        type: "object",
        properties: { summary: { $ref: "#/components/schemas/EnduranceSummary" } },
      },
    ],
  },
  EndurancePlanCreate: {
    type: "object",
    additionalProperties: false,
    required: ["planned_on", "title", "recipe"],
    properties: {
      client_request_id: {
        type: "string",
        description: "Replay key per account; the same content answers 200, other content 409.",
      },
      planned_on: { type: "string", format: "date" },
      title: { type: "string", minLength: 1, maxLength: 120 },
      notes: { type: ["string", "null"], maxLength: 2000 },
      recipe: { $ref: "#/components/schemas/EnduranceRecipe" },
    },
  },
  EndurancePlanUpdate: {
    type: "object",
    additionalProperties: false,
    required: ["planned_on", "title", "recipe", "revision"],
    properties: {
      planned_on: { type: "string", format: "date" },
      title: { type: "string", minLength: 1, maxLength: 120 },
      notes: { type: ["string", "null"], maxLength: 2000 },
      recipe: { $ref: "#/components/schemas/EnduranceRecipe" },
      revision: { type: "integer", minimum: 1 },
    },
  },
};

const stale = error(
  "Revision or recipe version conflict (stale, unsupported_recipe_version, request_id_reused)",
);

export const endurancePlanPaths = {
  "/api/endurance-plans": {
    get: {
      summary: "List the user's endurance drafts",
      description: "Private drafts only; another user's rows never appear.",
      security: [{ bearerAuth: [] }],
      parameters: [
        { name: "from", in: "query", schema: { type: "string", format: "date" } },
        { name: "to", in: "query", schema: { type: "string", format: "date" } },
      ],
      responses: {
        "200": {
          description: "Drafts",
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
        "400": error("Invalid date query (validation)"),
        "401": unauthorized,
      },
    },
    post: {
      summary: "Create an endurance draft",
      description:
        "Discipline and recipe_version come from recipe. With client_request_id the call is idempotent: the same content answers 200 with X-Idempotent-Replay, other content 409.",
      security: [{ bearerAuth: [] }],
      requestBody: jsonBody("EndurancePlanCreate"),
      responses: {
        "201": jsonResponse("Created, with computed summary", "EndurancePlanWithSummary"),
        "200": {
          ...jsonResponse("Replay of the stored draft", "EndurancePlanWithSummary"),
          headers: {
            "X-Idempotent-Replay": { schema: { type: "string" }, description: "true" },
          },
        },
        "400": error("Invalid envelope, recipe, or resolvable steps (validation)"),
        "401": unauthorized,
        "409": stale,
      },
    },
  },
  "/api/endurance-plans/{id}": {
    parameters: [idParameter],
    get: {
      summary: "Read one endurance draft",
      description:
        "404 for a missing or foreign id; 409 for a stored recipe version this Worker does not know.",
      security: [{ bearerAuth: [] }],
      responses: {
        "200": jsonResponse("Draft, with computed summary", "EndurancePlanWithSummary"),
        "401": unauthorized,
        "404": error("Missing or foreign"),
        "409": error("Unsupported stored recipe version (unsupported_recipe_version)"),
      },
    },
    put: {
      summary: "Replace an endurance draft",
      description:
        "Full replacement, guarded atomically by id, owner and revision. A stale revision answers 409 with the current one in details.revision.",
      security: [{ bearerAuth: [] }],
      requestBody: jsonBody("EndurancePlanUpdate"),
      responses: {
        "200": jsonResponse("Replaced, with computed summary", "EndurancePlanWithSummary"),
        "400": error("Invalid envelope, recipe, or resolvable steps (validation)"),
        "401": unauthorized,
        "404": error("Missing or foreign"),
        "409": stale,
      },
    },
    delete: {
      summary: "Delete an endurance draft",
      description: "The positive revision is checked in the same statement as owner and id.",
      security: [{ bearerAuth: [] }],
      parameters: [revisionParameter],
      responses: {
        "200": {
          description: "Deleted",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["deleted", "id"],
                properties: { deleted: { type: "boolean", enum: [true] }, id: { type: "string" } },
              },
            },
          },
        },
        "400": error("Missing or invalid revision (validation)"),
        "401": unauthorized,
        "404": error("Missing or foreign"),
        "409": stale,
      },
    },
  },
};
