// Tiers (ADR-018): the caller's entitlement from stammkneipe-billing and the Gold asset pack.
const bearer = [{ bearerAuth: [] }];

function errorResponse(description: string) {
  return {
    description,
    content: { "application/json": { schema: { $ref: "#/components/schemas/Error" } } },
  };
}

const UNAVAILABLE = errorResponse("Billing unreachable; retry");

export const entitlementPaths = {
  "/api/entitlement": {
    get: {
      summary: "The caller's tier with a signed proof from stammkneipe-billing",
      description:
        "Asks billing on every call; `Cache-Control: private, no-store`. A user without an Ory identity gets `tier: none` and no proof.",
      security: bearer,
      responses: {
        "200": {
          description: "Tier, proof, and its expiry",
          content: {
            "application/json": { schema: { $ref: "#/components/schemas/Entitlement" } },
          },
        },
        "401": errorResponse("Unauthorized"),
        "503": UNAVAILABLE,
      },
    },
  },
  "/api/entitlement/assets/gold": {
    get: {
      summary: "The Gold overlay pack (manifest and font) for tier plus or higher",
      description:
        "The server checks the tier with billing itself; a proof sent by the client counts for nothing. `Cache-Control: private, no-store`.",
      security: bearer,
      responses: {
        "200": {
          description: "The pack as stored in the private bucket",
          content: { "application/json": { schema: { $ref: "#/components/schemas/GoldPack" } } },
        },
        "401": errorResponse("Unauthorized"),
        "403": errorResponse("Tier below plus, or no Ory identity"),
        "404": errorResponse("Pack not uploaded yet"),
        "503": UNAVAILABLE,
      },
    },
  },
};

export const entitlementSchemas = {
  Entitlement: {
    type: "object",
    required: ["tier"],
    properties: {
      tier: { type: "string", enum: ["none", "plus", "premium", "vip"] },
      proof: {
        type: "string",
        description:
          'Compact JWS, ES256, header `{alg, kid}`, claims `{iss: "https://billing.stammkneipe.dev", sub, aud: "makarra", tier, iat, exp}`.',
      },
      expires_at: { type: "string", format: "date-time" },
      ory_id: {
        type: "string",
        description: "The caller's Kratos identity id; the proof's `sub` must equal it.",
      },
    },
  },
  GoldPack: {
    type: "object",
    required: ["version", "font"],
    properties: {
      version: { type: "integer", minimum: 1 },
      font: {
        type: "object",
        required: ["postscript_name", "data"],
        properties: {
          postscript_name: { type: "string" },
          license: { type: "string", examples: ["OFL-1.1"] },
          data: { type: "string", contentEncoding: "base64" },
        },
      },
    },
  },
};
