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

const deleted = {
  description: "Deleted",
  content: {
    "application/json": {
      schema: {
        type: "object",
        required: ["deleted", "id"],
        properties: { deleted: { const: true }, id: { type: "string" } },
      },
    },
  },
};

export const paths16 = {
  "/api/templates": {
    get: {
      summary: "The user's templates and routines, oldest first",
      security: bearer,
      responses: {
        "200": {
          description: "Templates",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["templates"],
                properties: {
                  templates: { type: "array", items: { $ref: "#/components/schemas/Template" } },
                },
              },
            },
          },
        },
        "401": errors["401"],
      },
    },
    post: {
      summary: "Create a template; with weekdays it plans the next 7 days right away",
      security: bearer,
      requestBody: body("TemplateCreate"),
      responses: {
        "200": json("Idempotent replay; header X-Idempotent-Replay: true", "Template"),
        "201": json("Created", "Template"),
        "400": errors["400"],
        "401": errors["401"],
        "404": json("Unknown exercise", "Error"),
        "409": json("A bike exercise", "Error"),
      },
    },
  },
  "/api/templates/{id}": {
    parameters: idParameter,
    get: {
      summary: "Read a template",
      security: bearer,
      responses: {
        "200": json("Template", "Template"),
        "401": errors["401"],
        "404": errors["404"],
      },
    },
    patch: {
      summary: "Update a template or routine; an active routine plans its new days right away",
      security: bearer,
      requestBody: body("TemplatePatch"),
      responses: {
        "200": json("Updated", "Template"),
        ...errors,
        "409": json("A bike exercise", "Error"),
      },
    },
    delete: {
      summary: "Delete a template; plans it already created stay",
      security: bearer,
      responses: { "200": deleted, "401": errors["401"], "404": errors["404"] },
    },
  },
  "/api/sessions/{id}/template": {
    parameters: idParameter,
    post: {
      summary: "Save a strength session as a template",
      description:
        "Copies the exercise order, one set per logged set with its reps and weight (cardio: its duration, distance, and level), and 120 s rest. weekdays is empty and weights progressive.",
      security: bearer,
      requestBody: body("TemplateFromSession"),
      responses: {
        "201": json("Created", "Template"),
        ...errors,
        "409": json("A bike or swim session", "Error"),
      },
    },
  },
};
