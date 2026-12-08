import { describe, expect, it } from "vitest";
import { z } from "zod";

import { appFetch } from "./auth-flow";
import { REDIRECT_URI } from "./oauth-flow";

const REGISTRATION = JSON.stringify({
  client_name: "Spam",
  redirect_uris: [REDIRECT_URI],
  token_endpoint_auth_method: "none",
});

function register(ip: string): Promise<Response> {
  return appFetch("/oauth/register", {
    method: "POST",
    headers: { "content-type": "application/json", "CF-Connecting-IP": ip },
    body: REGISTRATION,
  });
}

/** Registers from one address until the first refusal; returns every status in order. */
async function statusesUntilRefused(ip: string, attempts: number): Promise<number[]> {
  const statuses: number[] = [];

  for (let attempt = 0; attempt < attempts; attempt += 1) {
    // oxlint-disable-next-line no-await-in-loop -- the limiter counts requests in order.
    const response = await register(ip);
    statuses.push(response.status);

    if (response.status === 429) return statuses;
  }

  return statuses;
}

describe("oauth dynamic client registration limit", () => {
  it("refuses a burst from one address with 429 and an OAuth error body", async () => {
    const statuses = await statusesUntilRefused("203.0.113.10", 30);

    expect(statuses.at(-1)).toBe(429);
    expect(statuses.slice(0, -1).every((status) => status === 201)).toBe(true);
    expect(statuses.length).toBeGreaterThan(5);

    const refused = await register("203.0.113.10");

    expect(refused.status).toBe(429);
    expect(refused.headers.get("Retry-After")).toBe("60");
    expect(z.object({ error: z.string() }).parse(await refused.json()).error).toBe(
      "temporarily_unavailable",
    );
  });

  it("still registers a client from another address", async () => {
    expect((await register("203.0.113.11")).status).toBe(201);
  });
});
