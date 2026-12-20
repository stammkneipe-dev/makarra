const error = (description: string) => ({
  description,
  content: { "application/json": { schema: { $ref: "#/components/schemas/Error" } } },
});

const unauthorized = error("Unauthorized");

const idParameter = {
  name: "id",
  in: "path",
  required: true,
  schema: { type: "string" },
};

const planResponse = {
  description: "Plan",
  content: { "application/json": { schema: { $ref: "#/components/schemas/Plan" } } },
};

export const planEditingPaths = {
  "/api/plan-editing": {
    get: {
      summary: "Feature detection for plan editing",
      description:
        "Answers 200 on a Worker with plan editing (ADR-042). An older Worker answers 404: the app then hides the new actions and keeps the old ones.",
      security: [{ bearerAuth: [] }],
      responses: {
        "200": {
          description: "Capabilities",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["plan_editing"],
                properties: {
                  plan_editing: { $ref: "#/components/schemas/PlanEditing" },
                },
              },
            },
          },
        },
        "401": unauthorized,
      },
    },
  },
  "/api/plans/{id}/start": {
    parameters: [idParameter],
    post: {
      summary: "Mark a unit as started on a device",
      description:
        "The cross-device signal that protects a unit from move, exercise edit and delete. Idempotent: starting a started unit returns it with X-Idempotent-Replay: true. Does not consume A/B training.",
      security: [{ bearerAuth: [] }],
      responses: {
        "200": planResponse,
        "401": unauthorized,
        "404": error("Missing"),
        "409": error("The unit is done or skipped"),
      },
    },
  },
  "/api/plans/{id}/cancel": {
    parameters: [idParameter],
    post: {
      summary: "Cancel a started unit",
      description:
        "Clears started_at, sets cancelled_at and releases the unit for edits. Idempotent when it was not started. An optional expected_started_at makes a queued offline cancel safe: it only clears the lock it saw, a newer start is 409 stale.",
      security: [{ bearerAuth: [] }],
      requestBody: {
        required: false,
        content: {
          "application/json": {
            schema: { $ref: "#/components/schemas/CancelPlan" },
          },
        },
      },
      responses: {
        "200": planResponse,
        "400": error("Validation"),
        "401": unauthorized,
        "404": error("Missing"),
        "409": error("The start lock changed since the client read it"),
      },
    },
  },
  "/api/plan-series/preview": {
    post: {
      summary: "Preview a routine or program change",
      description:
        "Read-only. Lists the plans that would move, be edited, be skipped or stay, plus conflicts. Send week_start for a one-week change; omit it for a permanent change. The revision binds the scope and must be echoed to apply.",
      security: [{ bearerAuth: [] }],
      requestBody: {
        required: true,
        content: {
          "application/json": {
            schema: { $ref: "#/components/schemas/PlanSeriesPreviewRequest" },
          },
        },
      },
      responses: {
        "200": {
          description: "Preview",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["preview"],
                properties: { preview: { $ref: "#/components/schemas/PlanSeriesPreview" } },
              },
            },
          },
        },
        "400": error("Validation"),
        "401": unauthorized,
        "404": error("Unknown source or plan"),
        "409": error("The source unit is started or not planned"),
      },
    },
  },
  "/api/plan-series/apply": {
    post: {
      summary: "Apply a previewed routine or program change",
      description:
        "Recomputes the preview. An outdated revision is 409 stale_preview and writes nothing; conflicts are 409 series_conflict and write nothing. One atomic batch; untouched open plans are aligned, exceptions are kept.",
      security: [{ bearerAuth: [] }],
      requestBody: {
        required: true,
        content: {
          "application/json": {
            schema: { $ref: "#/components/schemas/PlanSeriesApplyRequest" },
          },
        },
      },
      responses: {
        "200": {
          description: "Applied",
          content: {
            "application/json": {
              schema: {
                type: "object",
                required: ["applied"],
                properties: { applied: { $ref: "#/components/schemas/PlanSeriesApplied" } },
              },
            },
          },
        },
        "400": error("Validation"),
        "401": unauthorized,
        "404": error("Unknown source or plan"),
        "409": error("Stale preview, conflicts, or a started unit"),
      },
    },
  },
};
