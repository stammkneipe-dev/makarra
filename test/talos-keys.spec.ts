import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import { appFetch, legacyToken, loginSessionCookie, userIdOf } from "./auth-flow";
import { gateCalls, setGateDown } from "./gate-flow";
import { identityGate } from "../src/identity-gate";
import { listTalosKeys } from "../src/talos";
import { mcpPost } from "./mcp-flow";

const TOOLS_LIST = JSON.stringify({ jsonrpc: "2.0", id: 1, method: "tools/list", params: {} });

/** The /mcp status for a key; 200 means the request reached the tools. */
async function mcpStatus(token: string): Promise<number> {
  return (await mcpPost(token, TOOLS_LIST)).status;
}

const KeySchema = z.object({
  id: z.uuid(),
  name: z.string(),
  kind: z.literal("talos"),
  expires_at: z.string(),
  revoked_at: z.null(),
  token: z.string().regex(/^stk_v1_[1-9A-HJ-NP-Za-km-z]{40,80}_[1-9A-HJ-NP-Za-km-z]{40,50}$/u),
});

const ListSchema = z.object({
  tokens: z.array(
    z.object({
      id: z.string(),
      name: z.string(),
      kind: z.enum(["talos", "legacy"]),
      expires_at: z.string().nullable(),
      revoked_at: z.string().nullable(),
    }),
  ),
});

function bearer(token: string, path: string, method = "GET"): Promise<Response> {
  return appFetch(path, { method, headers: { Authorization: "Bearer " + token } });
}

/** A signed-in user with an ft_ token from the dashboard and a fresh stk_ key over the API. */
async function userWithKey(subject: string) {
  const session = await loginSessionCookie({ subject, email: subject + "@example.com" });
  const legacy = await legacyToken(subject, "Legacy " + subject);

  const created = await appFetch("/api/tokens", {
    method: "POST",
    headers: { Authorization: "Bearer " + legacy, "content-type": "application/json" },
    body: JSON.stringify({ name: "Coach " + subject }),
  });

  expect(created.status).toBe(201);
  expect(created.headers.get("Cache-Control")).toBe("no-store");

  return { session, legacy, key: KeySchema.parse(await created.json()) };
}

/** Makes the cached verification older than 10 minutes, so the next request asks the gate. */
async function ageCache(token: string, minutes: number): Promise<void> {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(token));
  const hash = [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
  const verifiedAt = new Date(Date.now() - minutes * 60_000).toISOString();

  await env.DB.prepare("UPDATE talos_key_cache SET verified_at = ?2 WHERE key_hash = ?1")
    .bind(hash, verifiedAt)
    .run();
}

describe("talos api keys", () => {
  it("issues an stk_ key that reaches /api and /mcp and asks the gate once in 10 minutes", async () => {
    const { key } = await userWithKey("talos-hot");

    expect(Date.parse(key.expires_at) - Date.now()).toBeGreaterThan(364 * 86_400_000);
    expect((await bearer(key.token, "/api/profile")).status).toBe(200);
    expect((await bearer(key.token, "/api/stats/weeks")).status).toBe(200);
    expect(await gateCalls(key.token)).toBe(1);

    expect(await mcpStatus(key.token)).toBe(200);
    expect(await gateCalls(key.token)).toBe(1);

    const stored = await env.DB.prepare("SELECT key_hash FROM talos_key_cache WHERE key_hash = ?1")
      .bind(key.token)
      .first();

    expect(stored).toBeNull();
  });

  it("lists stk_ keys and ft_ tokens together", async () => {
    const { legacy, key } = await userWithKey("talos-list");
    const response = await bearer(legacy, "/api/tokens");
    const { tokens } = ListSchema.parse(await response.json());

    expect(tokens.map((entry) => [entry.kind, entry.name])).toEqual([
      ["talos", "Coach talos-list"],
      ["legacy", "Legacy talos-list"],
    ]);
    expect(tokens[0]?.id).toBe(key.id);
    expect(tokens[1]?.expires_at).toBeNull();
  });
});

describe("talos keys on account delete", () => {
  it("revokes the deleted account's keys in Talos and leaves other users' keys active", async () => {
    const owner = await userWithKey("talos-erase");
    const other = await userWithKey("talos-erase-other");
    const userId = await userIdOf("talos-erase");
    const body = JSON.stringify({ email: "talos-erase@example.com" });

    const deleted = await appFetch("/api/account", {
      method: "DELETE",
      headers: { Authorization: "Bearer " + owner.legacy, "content-type": "application/json" },
      body,
    });

    expect(deleted.status).toBe(200);

    const gate = identityGate(env);
    const talos = await listTalosKeys(gate, userId);

    expect(talos).toMatchObject({
      kind: "ok",
      value: [{ keyId: owner.key.id, status: "revoked" }],
    });
    expect((await bearer(owner.key.token, "/api/profile")).status).toBe(401);
    expect((await bearer(other.key.token, "/api/profile")).status).toBe(200);
  });
});

describe("talos api key revocation", () => {
  it("refuses a revoked key at once and keeps another user's key out of reach", async () => {
    const owner = await userWithKey("talos-revoke");
    const other = await userWithKey("talos-revoke-other");

    expect((await bearer(owner.key.token, "/api/profile")).status).toBe(200);

    const foreign = await bearer(other.key.token, "/api/tokens/" + owner.key.id, "DELETE");

    expect(foreign.status).toBe(404);

    const revoked = await bearer(owner.legacy, "/api/tokens/" + owner.key.id, "DELETE");

    expect(revoked.status).toBe(200);
    expect((await bearer(owner.key.token, "/api/profile")).status).toBe(401);
    expect(await mcpStatus(owner.key.token)).toBe(401);

    // Talos agrees once the cache entry is gone.
    await env.DB.prepare("DELETE FROM talos_key_cache WHERE talos_key_id = ?1")
      .bind(owner.key.id)
      .run();

    expect((await bearer(owner.key.token, "/api/profile")).status).toBe(401);
    expect((await bearer(other.key.token, "/api/profile")).status).toBe(200);
  });
});

describe("talos api keys while the gate is down", () => {
  it("admits a key verified in the last 24 hours and answers 503 for an unknown one", async () => {
    const { key } = await userWithKey("talos-down");

    expect((await bearer(key.token, "/api/profile")).status).toBe(200);

    await ageCache(key.token, 60);
    await setGateDown(key.token, true);

    expect((await bearer(key.token, "/api/profile")).status).toBe(200);
    expect(await mcpStatus(key.token)).toBe(200);

    await ageCache(key.token, 25 * 60);

    const stale = await bearer(key.token, "/api/profile");

    expect(stale.status).toBe(503);
    expect(stale.headers.get("Retry-After")).toBe("60");
    expect(await mcpStatus(key.token)).toBe(503);

    await setGateDown(key.token, false);

    expect((await bearer(key.token, "/api/profile")).status).toBe(200);
  });
});

describe("talos api keys never seen while the gate is down", () => {
  it("answers 503, not 401, for a key it has never seen, and keeps ft_ tokens independent", async () => {
    const { legacy } = await userWithKey("talos-unknown");
    const unseen = "stk_v1_" + "A".repeat(44) + "_" + "B".repeat(44);

    await setGateDown(unseen, true);

    const response = await bearer(unseen, "/api/profile");

    expect(response.status).toBe(503);
    expect(response.headers.get("Retry-After")).toBe("60");
    expect((await bearer(legacy, "/api/profile")).status).toBe(200);

    await setGateDown(unseen, false);

    expect((await bearer(unseen, "/api/profile")).status).toBe(401);
  });

  it("lists the ft_ tokens alone and refuses to issue while the gate is down", async () => {
    const { legacy } = await userWithKey("talos-list-down");
    const userId = await userIdOf("talos-list-down");

    // The list names the user id, the issue body the key name; both carry this user's id or name.
    await setGateDown(userId, true);
    await setGateDown("talos-list-down", true);

    const listed = ListSchema.parse(await (await bearer(legacy, "/api/tokens")).json());

    expect(listed.tokens.map((entry) => entry.kind)).toEqual(["legacy"]);

    const issue = await appFetch("/api/tokens", {
      method: "POST",
      headers: { Authorization: "Bearer " + legacy, "content-type": "application/json" },
      body: JSON.stringify({ name: "talos-list-down" }),
    });

    expect(issue.status).toBe(503);

    await setGateDown(userId, false);
    await setGateDown("talos-list-down", false);
  });
});
