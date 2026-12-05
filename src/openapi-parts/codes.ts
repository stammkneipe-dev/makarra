// Codes (ADR-018 billing): redeem a code from stammkneipe-billing for a link or a built-in program.
const bearer = [{ bearerAuth: [] }];

function errorResponse(description: string) {
  return {
    description,
    content: { "application/json": { schema: { $ref: "#/components/schemas/Error" } } },
  };
}

export const codePaths = {
  "/api/codes/redeem": {
    post: {
      summary: "Redeem a code for a link or a training program",
      description:
        "Billing checks the code for the caller (Kratos id, else `makarra:<user_id>`). Redeeming the same code again answers the same. A program code adds the built-in program to `GET /api/programs`. Refusals carry `details.reason`: `code_unknown`, `code_used_up`, `rate_limited`, `billing_unavailable`. `Cache-Control: private, no-store`.",
      security: bearer,
      requestBody: {
        required: true,
        content: {
          "application/json": { schema: { $ref: "#/components/schemas/CodeRedeemRequest" } },
        },
      },
      responses: {
        "200": {
          description: "What the code unlocked",
          content: {
            "application/json": { schema: { $ref: "#/components/schemas/CodeRedemption" } },
          },
        },
        "400": errorResponse("Missing or malformed code"),
        "401": errorResponse("Unauthorized"),
        "404": errorResponse("Unknown or expired code (`code_unknown`)"),
        "409": errorResponse("Code fully redeemed (`code_used_up`)"),
        "429": errorResponse("Too many failed attempts (`rate_limited`)"),
        "503": errorResponse("Billing unreachable; retry"),
      },
    },
  },
};

export const codeSchemas = {
  CodeRedeemRequest: {
    type: "object",
    required: ["code"],
    properties: {
      code: {
        type: "string",
        minLength: 1,
        maxLength: 64,
        description: "Case and spaces do not matter; billing normalizes.",
      },
    },
  },
  CodeRedemption: {
    oneOf: [
      {
        type: "object",
        required: ["kind", "url", "label"],
        properties: {
          kind: { type: "string", const: "link" },
          url: { type: "string", format: "uri", description: "Always https." },
          label: { type: "string" },
        },
      },
      {
        type: "object",
        required: ["kind", "program_id", "title", "label"],
        properties: {
          kind: { type: "string", const: "program" },
          program_id: { type: "string" },
          title: { type: "string", description: "The program's title in the request's language." },
          label: { type: "string" },
        },
      },
    ],
    discriminator: { propertyName: "kind" },
  },
};
