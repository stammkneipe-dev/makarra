// Strava export: one connection, local preview, one idempotent send per session.
const bearer = [{ bearerAuth: [] }];
const cookie = [{ cookieAuth: [] }];

function errorResponse(description: string) {
  return {
    description,
    content: { "application/json": { schema: { $ref: "#/components/schemas/Error" } } },
  };
}

const UNAUTHORIZED = errorResponse("Unauthorized");
const NOT_FOUND = errorResponse("Unknown id, or the Strava integration is off");
const CONFLICT = errorResponse("Already exported, pending, or not connected");
const UPSTREAM = errorResponse("Strava refused or the result is unclear; do not resend blindly");

const html = (description: string) => ({ description });

export const stravaPaths = {
  "/api/strava/connection": {
    get: {
      summary: "Strava connection state and feature flag",
      security: bearer,
      responses: {
        "200": {
          description: "Connection state; never a token or athlete id",
          content: {
            "application/json": {
              schema: { $ref: "#/components/schemas/StravaConnection" },
            },
          },
        },
        "401": UNAUTHORIZED,
      },
    },
    delete: {
      summary: "Disconnect Strava: revoke and delete the stored tokens",
      security: bearer,
      responses: {
        "200": {
          description: "Disconnected",
          content: {
            "application/json": {
              schema: {
                type: "object",
                properties: { disconnected: { type: "boolean" } },
              },
            },
          },
        },
        "401": UNAUTHORIZED,
        "404": NOT_FOUND,
      },
    },
  },
  "/api/strava/preview": {
    post: {
      summary: "Local Strava preview of one own session",
      description:
        "No network. Returns the missing or invalid fields, or the approved summary and optional set preview.",
      security: bearer,
      requestBody: {
        required: true,
        content: {
          "application/json": { schema: { $ref: "#/components/schemas/StravaPreviewRequest" } },
        },
      },
      responses: {
        "200": {
          description: "The preview",
          content: {
            "application/json": {
              schema: { $ref: "#/components/schemas/StravaPreviewResponse" },
            },
          },
        },
        "400": errorResponse("Invalid body"),
        "401": UNAUTHORIZED,
        "404": NOT_FOUND,
      },
    },
  },
  "/api/strava/exports": {
    post: {
      summary: "Send one session to Strava",
      description:
        "Reserves the session locally first, then POSTs the prepared form with the stored token. A repeated call never sends twice: a sent export replays with X-Idempotent-Replay, any other state is a conflict.",
      security: bearer,
      requestBody: {
        required: true,
        content: {
          "application/json": { schema: { $ref: "#/components/schemas/StravaExportRequest" } },
        },
      },
      responses: {
        "201": {
          description: "Sent",
          content: {
            "application/json": {
              schema: { $ref: "#/components/schemas/StravaExportResponse" },
            },
          },
        },
        "200": {
          description: "Already sent; the same answer, no second POST",
          content: {
            "application/json": {
              schema: { $ref: "#/components/schemas/StravaExportResponse" },
            },
          },
        },
        "400": errorResponse("The preview is not ready"),
        "401": UNAUTHORIZED,
        "404": NOT_FOUND,
        "409": CONFLICT,
        "502": UPSTREAM,
      },
    },
  },
  "/api/strava/exports/{sessionId}": {
    get: {
      summary: "The export record of one session",
      security: bearer,
      parameters: [{ name: "sessionId", in: "path", required: true, schema: { type: "string" } }],
      responses: {
        "200": {
          description: "The record",
          content: {
            "application/json": {
              schema: { $ref: "#/components/schemas/StravaExportResponse" },
            },
          },
        },
        "401": UNAUTHORIZED,
        "404": NOT_FOUND,
      },
    },
  },
  "/strava/connect": {
    get: {
      summary: "Start the Strava authorization (browser session)",
      description:
        "One-time state bound to the session and callback. Asks exactly activity:write. client=ios or android returns to makarra://strava/connected.",
      security: cookie,
      parameters: [
        {
          name: "client",
          in: "query",
          required: false,
          schema: { type: "string", enum: ["web", "ios", "android"] },
        },
      ],
      responses: {
        "302": { description: "Redirect to Strava, or to /login without a session" },
        "404": html("The integration is off"),
      },
    },
  },
  "/strava/callback": {
    get: {
      summary: "Strava callback: exchange the code in the Worker",
      security: cookie,
      parameters: [
        { name: "state", in: "query", required: true, schema: { type: "string" } },
        { name: "code", in: "query", required: false, schema: { type: "string" } },
        { name: "error", in: "query", required: false, schema: { type: "string" } },
      ],
      responses: {
        "302": { description: "Back to the dashboard or the app, with a status" },
        "404": html("The integration is off"),
      },
    },
  },
  "/strava/disconnect": {
    post: {
      summary: "Disconnect Strava (browser session)",
      security: cookie,
      responses: {
        "302": { description: "Back to /dashboard" },
        "404": html("The integration is off"),
      },
    },
  },
  "/strava/export": {
    get: {
      summary: "Export entry: recent sessions and their export state (browser session)",
      security: cookie,
      responses: {
        "200": html("HTML list"),
        "302": { description: "To /login without a session" },
        "404": html("The integration is off"),
      },
    },
  },
  "/strava/export/{id}": {
    get: {
      summary: "Preview and confirm one session (browser session)",
      security: cookie,
      parameters: [{ name: "id", in: "path", required: true, schema: { type: "string" } }],
      responses: {
        "200": html("HTML form with the preview"),
        "302": { description: "To /login without a session" },
        "404": html("Unknown session or the integration is off"),
      },
    },
    post: {
      summary: "Preview or send one session (browser session)",
      security: cookie,
      parameters: [{ name: "id", in: "path", required: true, schema: { type: "string" } }],
      requestBody: {
        required: true,
        content: {
          "application/x-www-form-urlencoded": {
            schema: {
              type: "object",
              properties: {
                action: { type: "string", enum: ["preview", "send"] },
                start_local: { type: "string" },
                utc_offset_min: { type: "integer" },
                elapsed_min: { type: "string" },
                visibility: {
                  type: "string",
                  enum: ["account_default", "followers_only", "only_me"],
                },
              },
              required: ["action", "start_local", "utc_offset_min", "elapsed_min", "visibility"],
            },
          },
        },
      },
      responses: {
        "200": html("HTML with the preview"),
        "302": { description: "Back to the session page, or to /login" },
        "404": html("Unknown session or the integration is off"),
      },
    },
  },
};
