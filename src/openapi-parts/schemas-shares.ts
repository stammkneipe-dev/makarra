// Read-only sharing (#81).
const shareResources = {
  type: "array",
  items: { type: "string", enum: ["training", "bodyweight"] },
};

const grantAreas = {
  ...shareResources,
  items: { $ref: "#/components/schemas/ShareResource" },
  minItems: 1,
  maxItems: 3,
};

const pending = {
  type: "object",
  required: ["id", "resources", "expires_at"],
  properties: {
    id: { type: "string", format: "uuid" },
    resources: grantAreas,
    expires_at: { type: "string", format: "date-time" },
  },
};

const shareEntries = { type: "array", items: { $ref: "#/components/schemas/ShareEntry" } };

import { stravaSchemas } from "./strava-schemas";

export const shareSchemas = {
  ...stravaSchemas,
  RequestSelection: {
    type: "object",
    additionalProperties: false,
    required: ["resources"],
    properties: { resources: grantAreas },
  },
  PendingRequests: { type: "array", items: pending },
  RequestLink: {
    ...pending,
    required: [...pending.required, "url"],
    properties: { ...pending.properties, url: { type: "string", format: "uri" } },
  },
  RequestPreview: {
    ...pending,
    required: [...pending.required, "viewer_id", "display_name", "email"],
    properties: {
      ...pending.properties,
      viewer_id: { type: "string" },
      display_name: { type: "string" },
      email: { type: "string" },
    },
  },
  ShareResource: {
    type: "string",
    enum: ["training", "bodyweight", "plans"],
    description:
      "training: sessions, sets, and week stats. bodyweight: weigh-ins and the trend. plans: manage own trainer-authored plans.",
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
      resources: grantAreas,
    },
  },
  SharesResponse: {
    type: "object",
    required: ["outgoing", "incoming"],
    properties: { outgoing: shareEntries, incoming: shareEntries },
  },
};
