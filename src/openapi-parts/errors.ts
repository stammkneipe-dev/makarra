export const errorSchemas = {
  Error: {
    type: "object",
    required: ["error"],
    properties: {
      error: {
        type: "object",
        required: ["code", "message"],
        properties: {
          code: {
            type: "string",
            enum: [
              "unauthorized",
              "forbidden",
              "validation",
              "not_found",
              "conflict",
              "internal",
              "client_outdated",
            ],
          },
          message: {
            type: "string",
          },
          details: {
            $ref: "#/components/schemas/ErrorDetails",
          },
        },
      },
    },
  },
  ErrorDetails: {
    type: "object",
    properties: {
      id: {
        type: "string",
      },
      reason: {
        type: "string",
      },
      issues: {
        type: "array",
        items: {
          type: "object",
          required: ["path", "message"],
          properties: {
            path: {
              type: "string",
            },
            message: {
              type: "string",
            },
          },
        },
      },
      platform: {
        type: "string",
        description: "client_outdated: the platform below its minimum.",
      },
      minimum: {
        type: "string",
        description: "client_outdated: the version the app must reach.",
      },
      store_url: {
        type: "string",
        description: "client_outdated: where to update, when configured.",
      },
    },
  },
};
