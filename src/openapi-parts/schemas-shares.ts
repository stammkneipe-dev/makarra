// Read-only sharing (#81).
const shareResources = {
  type: "array",
  items: { $ref: "#/components/schemas/ShareResource" },
};

const shareEntries = { type: "array", items: { $ref: "#/components/schemas/ShareEntry" } };

export const shareSchemas = {
  ShareResource: {
    type: "string",
    enum: ["training", "bodyweight"],
    description: "training: sessions, sets, and week stats. bodyweight: weigh-ins and the trend.",
  },
  ShareCreate: {
    type: "object",
    required: ["resources"],
    additionalProperties: false,
    properties: { resources: { ...shareResources, minItems: 1, maxItems: 2 } },
  },
  ShareInvitation: {
    type: "object",
    required: ["url", "resources", "expires_at"],
    properties: {
      url: {
        type: "string",
        format: "uri",
        description: "/share/accept?code=…, for the share sheet. Shown once.",
      },
      resources: shareResources,
      expires_at: { type: "string", format: "date-time" },
    },
  },
  ShareInvitationPreview: {
    type: "object",
    required: ["owner_id", "owner_name", "resources", "expires_at"],
    properties: {
      owner_id: { type: "string" },
      owner_name: { type: "string" },
      resources: shareResources,
      expires_at: { type: "string", format: "date-time" },
    },
  },
  ShareEntry: {
    type: "object",
    required: ["user_id", "display_name", "resources"],
    properties: {
      user_id: { type: "string" },
      display_name: { type: "string" },
      resources: shareResources,
    },
  },
  SharesResponse: {
    type: "object",
    required: ["outgoing", "incoming"],
    properties: { outgoing: shareEntries, incoming: shareEntries },
  },
};
