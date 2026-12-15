export const paths3 = {
  "/api/tokens/{id}": {
    parameters: [
      {
        name: "id",
        in: "path",
        required: true,
        schema: {
          type: "string",
        },
      },
    ],
    delete: {
      summary: "Revoke an API token",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Revoked",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Deleted",
              },
            },
          },
        },
        "404": {
          description: "Missing or another user's token",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Error",
              },
            },
          },
        },
        "503": {
          description: "Identity service unreachable; retry",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Error",
              },
            },
          },
        },
      },
    },
  },
  "/export": {
    get: {
      summary: "Account export as a JSON download (browser session); the app opens it in Safari",
      description:
        "Deprecated: the app moves to GET /api/export with its bearer token. Kept until no installed build opens this page.",
      deprecated: true,
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "JSON export document as an attachment",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Export",
              },
            },
          },
        },
        "302": {
          description: "Redirect to /login without a valid session; the login returns to /export",
        },
      },
    },
  },
  "/api/export": {
    get: {
      summary: "One JSON document with everything the user owns",
      description:
        "5 exports a minute per user, counted together with the /export download; then 429 rate_limited with Retry-After.",
      security: [
        {
          bearerAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "Export document",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Export",
              },
            },
          },
        },
        "401": {
          description: "Unauthorized",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Error",
              },
            },
          },
        },
        "429": {
          description: "Too many exports (`rate_limited`); retry after Retry-After seconds",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Error",
              },
            },
          },
        },
      },
    },
  },
  "/api/account": {
    delete: {
      summary: "Delete the account after confirming the email",
      description:
        'Body { "email": string } must match the account email. On a match the users row is deleted and every foreign key cascades, including the token that made the request.',
      security: [
        {
          bearerAuth: [],
        },
      ],
      requestBody: {
        content: {
          "application/json": {
            schema: {
              type: "object",
              required: ["email"],
              properties: {
                email: {
                  type: "string",
                  format: "email",
                },
              },
            },
          },
        },
      },
      responses: {
        "200": {
          description: "Deleted",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Deleted",
              },
            },
          },
        },
        "400": {
          description: "Email does not match the account",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Error",
              },
            },
          },
        },
        "401": {
          description: "Unauthorized",
          content: {
            "application/json": {
              schema: {
                $ref: "#/components/schemas/Error",
              },
            },
          },
        },
      },
    },
  },
  "/import": {
    get: {
      summary: "German workout import form (browser session)",
      description:
        "Upload a Hevy, Strong, or FitNotes CSV export. The file stays in the user's account and no third-party service is called.",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "HTML upload form",
        },
        "302": {
          description: "Redirect to /login without a valid session",
        },
      },
    },
  },
  "/import/preview": {
    post: {
      summary: "Parse an uploaded CSV and show the review with the exercise mapping",
      description:
        "multipart/form-data with file, or urlencoded csv text, and an optional source (hevy, strong, fitnotes). Same-origin Origin header required. Body at most 1 MB.",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "HTML review page with unmatched exercise names",
        },
        "400": {
          description: "No CSV, an unknown format, or an unreadable file",
        },
        "403": {
          description: "Missing or foreign Origin header",
        },
        "413": {
          description: "File above 1 MB",
        },
      },
    },
  },
  "/import/commit": {
    post: {
      summary: "Write the reviewed workouts and skip every one already imported",
      description:
        "Form fields batch and action=import|cancel, plus map:<source name> for each unmatched name. Same-origin Origin header required. Importing the same file twice adds nothing.",
      security: [
        {
          cookieAuth: [],
        },
      ],
      responses: {
        "200": {
          description: "HTML result with imported and skipped counts",
        },
        "302": {
          description: "Redirect to /import after cancel, or to /login without a session",
        },
        "400": {
          description: "Expired batch or a chosen name the catalog does not know",
        },
        "403": {
          description: "Missing or foreign Origin header",
        },
      },
    },
  },
};
