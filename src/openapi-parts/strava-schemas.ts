const startSchema = {
  type: ["object", "null"],
  description: "The confirmed wall clock and UTC offset; null until the dialog has both.",
  properties: {
    local: { type: "string", description: "YYYY-MM-DDTHH:MM local wall clock" },
    utc_offset_s: { type: ["integer", "null"], description: "Seconds east of UTC" },
  },
  required: ["local", "utc_offset_s"],
};

const previewRequest = {
  type: "object",
  additionalProperties: false,
  properties: {
    session_id: { type: "string" },
    start: startSchema,
    elapsed_s: {
      type: ["integer", "null"],
      description:
        "Confirmed total seconds including pauses; bike and swim propose their duration.",
    },
    include_sets: { type: "boolean", description: "Adds the optional local set preview." },
  },
  required: ["session_id", "start", "elapsed_s"],
};

const exportRequest = {
  type: "object",
  additionalProperties: false,
  properties: {
    session_id: { type: "string" },
    start: startSchema,
    elapsed_s: { type: ["integer", "null"] },
    visibility: {
      type: "string",
      enum: ["account_default", "followers_only", "only_me"],
      description: "account_default omits the field; the activity can then be public.",
    },
  },
  required: ["session_id", "start", "elapsed_s", "visibility"],
};

const exportRecord = {
  type: "object",
  properties: {
    id: { type: "string" },
    session_id: { type: "string" },
    sport_type: { type: "string" },
    visibility: { type: "string", enum: ["account_default", "followers_only", "only_me"] },
    status: { type: "string", enum: ["pending", "sent", "unknown", "failed"] },
    strava_activity_id: { type: ["string", "null"] },
    created_at: { type: "string" },
    updated_at: { type: "string" },
  },
  required: [
    "id",
    "session_id",
    "sport_type",
    "visibility",
    "status",
    "strava_activity_id",
    "created_at",
    "updated_at",
  ],
};

export const stravaSchemas = {
  StravaConnection: {
    type: "object",
    properties: {
      enabled: { type: "boolean", description: "False while the deployment has no Strava client." },
      connected: { type: "boolean" },
      connected_at: { type: ["string", "null"] },
      scope: { type: ["string", "null"] },
    },
    required: ["enabled", "connected", "connected_at", "scope"],
  },
  StravaPreviewRequest: previewRequest,
  StravaExportRequest: exportRequest,
  StravaExportRecord: exportRecord,
  StravaExportResponse: {
    type: "object",
    properties: { export: { $ref: "#/components/schemas/StravaExportRecord" } },
    required: ["export"],
  },
  StravaPreviewResponse: {
    type: "object",
    description:
      "The S1 preview: incomplete with missing fields, invalid with issues, or ready with a summary.",
    properties: {
      preview: {
        type: "object",
        properties: {
          status: { type: "string", enum: ["incomplete", "invalid", "ready"] },
          missing: { type: "array", items: { type: "string" } },
          issues: { type: "array", items: { type: "object" } },
          summary: { type: "object" },
          sets: { type: ["array", "null"], items: { type: "object" } },
        },
        required: ["status"],
      },
    },
    required: ["preview"],
  },
};
