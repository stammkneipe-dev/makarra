import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { z } from "zod";

import { GOLD_PACK_KEY } from "../src/routes/entitlement";
import { appFetch, createBrowserToken } from "./auth-flow";
import { ORY_ONLY, sessionOf, stageLogin } from "./ory-flow";
import { send, userToken } from "./training-flow";

// The billing double (test/billing-double.ts) answers by the prefix of the Ory id.

const EntitlementSchema = z.strictObject({
  tier: z.enum(["none", "plus", "premium", "vip"]),
  proof: z.string().optional(),
  expires_at: z.iso.datetime().optional(),
  ory_id: z.string().optional(),
});

const PACK = JSON.stringify({
  version: 1,
  font: { postscript_name: "MakarraGold-Regular", license: "OFL-1.1", data: "AAEAAA==" },
});

const TIERS = ["plus", "premium", "vip"] as const;

/** A bearer token for a user who signed in through Ory with this Kratos id. */
async function oryToken(oryId: string): Promise<string> {
  const callback = await stageLogin(ORY_ONLY, "ory", {
    subject: oryId,
    email: oryId + "@ory.test",
  });

  return createBrowserToken(sessionOf(callback), "Coach " + oryId);
}

async function entitlementOf(token: string) {
  const response = await send(token, "GET", "/api/entitlement");

  expect(response.status).toBe(200);
  expect(response.headers.get("cache-control")).toBe("private, no-store");

  return EntitlementSchema.parse(await response.json());
}

function goldPack(token: string): Promise<Response> {
  // A client claiming a tier changes nothing; the server asks billing itself.
  return appFetch("/api/entitlement/assets/gold", {
    headers: { Authorization: "Bearer " + token, "X-Tier": "vip" },
  });
}

describe("GET /api/entitlement", () => {
  it.each(TIERS)("passes billing's %s and proof on for the Ory id", async (tier) => {
    const oryId = tier + "-" + crypto.randomUUID();
    const body = await entitlementOf(await oryToken(oryId));

    expect(body.tier).toBe(tier);
    expect(body.proof).toBe("test-proof." + oryId + ".makarra");
    expect(body.ory_id).toBe(oryId);
    expect(Date.parse(String(body.expires_at))).toBeGreaterThan(Date.now());
  });

  it("reports none with billing's proof for an Ory user without a tier", async () => {
    const oryId = "free-" + crypto.randomUUID();
    const body = await entitlementOf(await oryToken(oryId));

    expect(body.tier).toBe("none");
    expect(body.proof).toBe("test-proof." + oryId + ".makarra");
  });

  it("answers none without a proof for a user without an Ory identity", async () => {
    // The test provider is a different issuer; this user never signed in through Ory.
    const body = await entitlementOf(await userToken("vip-unlinked"));

    expect(body).toEqual({ tier: "none" });
  });

  it.each(["down-", "broken-"])("answers 503 when billing is %s", async (prefix) => {
    const token = await oryToken(prefix + crypto.randomUUID());
    const response = await send(token, "GET", "/api/entitlement");

    expect(response.status).toBe(503);
    expect(response.headers.get("cache-control")).toBe("private, no-store");
  });

  it.each(["/api/entitlement", "/api/entitlement/assets/gold"])(
    "%s needs a token",
    async (path) => {
      expect((await appFetch(path)).status).toBe(401);
    },
  );
});

describe("GET /api/entitlement/assets/gold", () => {
  beforeEach(async () => {
    await env.PREMIUM_ASSETS.put(GOLD_PACK_KEY, PACK);
  });

  it.each(TIERS)("streams the pack privately for %s", async (tier) => {
    const response = await goldPack(await oryToken(tier + "-" + crypto.randomUUID()));

    expect(response.status).toBe(200);
    expect(response.headers.get("cache-control")).toBe("private, no-store");
    expect(await response.text()).toBe(PACK);
  });

  it("refuses an Ory user without a tier", async () => {
    const response = await goldPack(await oryToken("free-" + crypto.randomUUID()));

    expect(response.status).toBe(403);
    expect(response.headers.get("cache-control")).toBe("private, no-store");
    expect(await response.text()).not.toContain("MakarraGold");
  });

  it("refuses a user without an Ory identity", async () => {
    const response = await goldPack(await userToken("plus-unlinked"));

    expect(response.status).toBe(403);
    expect(await response.text()).not.toContain("MakarraGold");
  });

  it("answers 503 instead of the pack when billing is down", async () => {
    const response = await goldPack(await oryToken("down-" + crypto.randomUUID()));

    expect(response.status).toBe(503);
  });

  it("answers 404 while no pack is uploaded", async () => {
    await env.PREMIUM_ASSETS.delete(GOLD_PACK_KEY);

    const response = await goldPack(await oryToken("vip-" + crypto.randomUUID()));

    expect(response.status).toBe(404);
  });
});
