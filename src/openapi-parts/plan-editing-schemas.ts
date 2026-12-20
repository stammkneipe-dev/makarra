export const planEditingSchemas = {
  CancelPlan: {
    type: "object",
    additionalProperties: false,
    properties: {
      expected_started_at: {
        type: ["string", "null"],
        description:
          "The started_at the client last saw. Omit for the legacy unconditional cancel. A mismatch is 409 with details.reason stale; an already clear unit is 200.",
      },
    },
  },
  PlanSeriesSource: {
    oneOf: [
      {
        type: "object",
        additionalProperties: false,
        required: ["kind", "template_id"],
        properties: { kind: { const: "routine" }, template_id: { type: "string" } },
      },
      {
        type: "object",
        additionalProperties: false,
        required: ["kind", "program_run_id"],
        properties: { kind: { const: "program" }, program_run_id: { type: "string" } },
      },
    ],
  },
  PlanSeriesChange: {
    oneOf: [
      {
        type: "object",
        additionalProperties: false,
        required: ["kind", "weekdays"],
        properties: {
          kind: { const: "weekdays" },
          weekdays: {
            type: "array",
            maxItems: 7,
            items: { type: "integer", minimum: 1, maximum: 7 },
            description: "ISO weekdays, sorted and unique. A program keeps its sessions per week.",
          },
        },
      },
      {
        type: "object",
        additionalProperties: false,
        required: ["kind", "plan_id", "exercises"],
        properties: {
          kind: { const: "exercises" },
          plan_id: {
            type: "string",
            description: "A unit of the source whose exercises are the new targets.",
          },
          exercises: {
            type: "array",
            minItems: 1,
            maxItems: 30,
            items: { $ref: "#/components/schemas/PlanCreate/properties/exercises/items" },
          },
        },
      },
    ],
  },
  PlanSeriesPreviewRequest: {
    type: "object",
    additionalProperties: false,
    required: ["source", "change"],
    properties: {
      source: { $ref: "#/components/schemas/PlanSeriesSource" },
      change: { $ref: "#/components/schemas/PlanSeriesChange" },
      week_start: {
        type: "string",
        format: "date",
        description:
          "ISO Monday. Present: only that week changes, no template or run change. Absent: permanent.",
      },
      skip_plan_ids: {
        type: "array",
        maxItems: 30,
        items: { type: "string" },
        description: "Plans explicitly left out for a one-time frequency reduction.",
      },
    },
  },
  PlanSeriesApplyRequest: {
    allOf: [
      { $ref: "#/components/schemas/PlanSeriesPreviewRequest" },
      {
        type: "object",
        required: ["revision"],
        properties: {
          revision: { type: "string", description: "The preview's revision, unchanged." },
        },
      },
    ],
  },
  PlanSeriesEntry: {
    type: "object",
    required: [
      "plan_id",
      "action",
      "reason",
      "from_on",
      "to_on",
      "from_weekday",
      "to_weekday",
      "title",
      "program_session",
    ],
    properties: {
      plan_id: { type: "string" },
      action: { type: "string", enum: ["move", "edit", "skip", "keep"] },
      reason: {
        type: "string",
        enum: [
          "weekday_changed",
          "exercise_changed",
          "explicit",
          "unchanged",
          "today",
          "past",
          "started",
          "edited",
          "status",
        ],
      },
      from_on: { type: "string", format: "date" },
      to_on: { type: "string", format: "date" },
      from_weekday: { type: "integer", minimum: 1, maximum: 7 },
      to_weekday: { type: "integer", minimum: 1, maximum: 7 },
      title: { type: "string" },
      program_session: { type: ["integer", "null"] },
    },
  },
  PlanSeriesPreview: {
    type: "object",
    required: [
      "source",
      "change",
      "week_start",
      "skip_plan_ids",
      "revision",
      "today",
      "entries",
      "creates",
      "conflicts",
      "summary",
    ],
    properties: {
      source: {
        type: "object",
        required: ["kind", "id", "title"],
        properties: {
          kind: { type: "string", enum: ["routine", "program"] },
          id: { type: "string" },
          title: { type: "string" },
        },
      },
      change: { $ref: "#/components/schemas/PlanSeriesChange" },
      week_start: { type: ["string", "null"], format: "date" },
      skip_plan_ids: { type: "array", items: { type: "string" } },
      revision: { type: "string" },
      today: { type: "string", format: "date" },
      entries: { type: "array", items: { $ref: "#/components/schemas/PlanSeriesEntry" } },
      creates: {
        type: "array",
        items: {
          type: "object",
          required: ["planned_on", "origin_weekday", "title", "program_session"],
          properties: {
            planned_on: { type: "string", format: "date" },
            origin_weekday: { type: "integer", minimum: 1, maximum: 7 },
            title: { type: "string" },
            program_session: { type: ["integer", "null"] },
          },
        },
      },
      conflicts: {
        type: "array",
        items: {
          type: "object",
          required: ["plan_id", "reason", "target_on", "occupied_by"],
          properties: {
            plan_id: { type: "string" },
            reason: { type: "string", enum: ["target_occupied", "duplicate_target"] },
            target_on: { type: "string", format: "date" },
            occupied_by: { type: ["string", "null"] },
          },
        },
      },
      summary: {
        type: "object",
        required: ["move", "edit", "skip", "keep", "create", "conflicts"],
        properties: {
          move: { type: "integer" },
          edit: { type: "integer" },
          skip: { type: "integer" },
          keep: { type: "integer" },
          create: { type: "integer" },
          conflicts: { type: "integer" },
        },
      },
    },
  },
  PlanSeriesApplied: {
    type: "object",
    required: [
      "source",
      "change",
      "revision",
      "moved",
      "edited",
      "skipped",
      "kept",
      "created",
      "source_updated_at",
      "plans",
    ],
    properties: {
      source: { $ref: "#/components/schemas/PlanSeriesSourceView" },
      change: { $ref: "#/components/schemas/PlanSeriesChange" },
      revision: { type: "string" },
      moved: {
        type: "array",
        items: {
          type: "object",
          required: ["plan_id", "from_on", "to_on"],
          properties: {
            plan_id: { type: "string" },
            from_on: { type: "string", format: "date" },
            to_on: { type: "string", format: "date" },
          },
        },
      },
      edited: {
        type: "array",
        items: { type: "object", properties: { plan_id: { type: "string" } } },
      },
      skipped: {
        type: "array",
        items: { type: "object", properties: { plan_id: { type: "string" } } },
      },
      kept: {
        type: "array",
        items: {
          type: "object",
          properties: { plan_id: { type: "string" }, reason: { type: "string" } },
        },
      },
      created: {
        type: "array",
        items: {
          type: "object",
          properties: {
            plan_id: { type: "string" },
            planned_on: { type: "string", format: "date" },
          },
        },
      },
      source_updated_at: { type: "string", format: "date-time" },
      plans: { type: "array", items: { $ref: "#/components/schemas/Plan" } },
    },
  },
  PlanSeriesSourceView: {
    type: "object",
    required: ["kind", "id", "title"],
    properties: {
      kind: { type: "string", enum: ["routine", "program"] },
      id: { type: "string" },
      title: { type: "string" },
    },
  },
};
