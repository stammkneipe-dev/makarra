import { describe, expect, it } from "vitest";
import { z } from "zod";

import { appFetch, loginSessionCookie } from "./auth-flow";
import { ExportSchema, weighIn } from "./read-flow";
import { createBike, createStrength, send, userToken } from "./training-flow";

const RefusalSchema = z.object({
  error: z.object({ code: z.string(), details: z.object({ reason: z.string() }) }),
});

/** Calls until the first refusal; returns every status in order. */
async function statusesUntilRefused(
  call: () => Promise<Response>,
  attempts: number,
): Promise<number[]> {
  const statuses: number[] = [];

  for (let attempt = 0; attempt < attempts; attempt += 1) {
    // oxlint-disable-next-line no-await-in-loop -- the limiter counts requests in order.
    const response = await call();
    statuses.push(response.status);

    if (response.status === 429) return statuses;
  }

  return statuses;
}

describe("export limit", () => {
  it("refuses a burst from one user with 429 rate_limited and Retry-After", async () => {
    const token = await userToken("export-burst");
    const statuses = await statusesUntilRefused(() => send(token, "GET", "/api/export"), 30);

    expect(statuses.at(-1)).toBe(429);
    expect(statuses.slice(0, -1).every((status) => status === 200)).toBe(true);
    expect(statuses.length).toBeGreaterThan(2);

    const refused = await send(token, "GET", "/api/export");

    expect(refused.status).toBe(429);
    expect(refused.headers.get("Retry-After")).toBe("60");
    expect(RefusalSchema.parse(await refused.json()).error).toMatchObject({
      code: "conflict",
      details: { reason: "rate_limited" },
    });
  });

  it("still exports for another user", async () => {
    const token = await userToken("export-other");

    expect((await send(token, "GET", "/api/export")).status).toBe(200);
  });

  it("counts the browser download against the same user", async () => {
    const subject = "export-page-burst";
    const session = await loginSessionCookie({ subject, email: subject + "@example.com" });
    const download = () => appFetch("/export", { headers: { Cookie: session } });
    const statuses = await statusesUntilRefused(download, 30);

    expect(statuses.at(-1)).toBe(429);
  });
});

describe("export of a multi-session account", () => {
  it("holds every session and nothing of another user", async () => {
    const token = await userToken("export-many");
    const other = await userToken("export-many-other");
    const days = ["2026-11-02", "2026-11-04", "2026-11-06", "2026-11-09", "2026-11-11"];
    const own: string[] = [];

    for (const day of days) {
      // oxlint-disable-next-line no-await-in-loop -- sessions are created in date order.
      own.push((await createStrength(token, day)).id);
    }

    own.push((await createBike(token, "2026-11-12")).id);
    await weighIn(token, "2026-11-12", 81);

    const foreign = await createStrength(other, "2026-11-04");
    const response = await send(token, "GET", "/api/export");

    expect(response.status).toBe(200);

    const document = ExportSchema.parse(await response.json());

    const ids: string[] = [];

    for (const session of document.sessions) ids.push(session.id);

    expect(ids).toEqual(own);
    expect(JSON.stringify(document)).not.toContain(foreign.id);
  });
});
