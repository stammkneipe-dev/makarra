import { exports } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

describe("GET /api/health", () => {
  it("answers ok publicly, without a token", async () => {
    const response = await exports.default.fetch("http://localhost/api/health");
    expect(response.status).toBe(200);
    expect(await response.json()).toEqual({ ok: true });
  });

  it("keeps every other path at 501", async () => {
    const response = await exports.default.fetch("http://localhost/api/no-such-route");
    expect(response.status).toBe(501);
    expect(await response.json()).toEqual({
      error: { code: "not_implemented", message: "Not implemented." },
    });
  });
});
