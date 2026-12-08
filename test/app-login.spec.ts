import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import { appFetch, cookieOf, rowCount } from "./auth-flow";
import { driveAppLogin, exchange, handoffCode } from "./app-login-flow";

const ExchangeSchema = z.strictObject({ token: z.string().regex(/^ft_[A-Za-z0-9_-]{43}$/u) });

function exchangeAs(code: string): Promise<Response> {
  return exchange(code, "Oscar");
}

describe("app login handoff", () => {
  it("hands the app a one-time code instead of a session cookie", async () => {
    const callback = await driveAppLogin("app-user");

    expect(callback.status).toBe(302);
    expect(cookieOf(callback.headers.getSetCookie(), "ft_session")).toBe("");

    const code = handoffCode(callback);

    expect(code.length).toBeGreaterThan(20);
    expect(
      await rowCount("SELECT count(*) AS n FROM login_handoffs WHERE code_hash = ?1", code),
    ).toBe(0);
  });
});

describe("app login exchange", () => {
  it("exchanges the code once for an app token that reaches the api", async () => {
    const code = handoffCode(await driveAppLogin("app-exchange"));
    const first = await exchangeAs(code);

    expect(first.status).toBe(200);
    expect(first.headers.get("cache-control")).toBe("no-store");

    const { token } = ExchangeSchema.parse(await first.json());

    const profile = await appFetch("/api/profile", {
      headers: { Authorization: "Bearer " + token },
    });

    expect(profile.status).toBe(200);
    expect(
      await rowCount(
        "SELECT count(*) AS n FROM api_tokens WHERE source = 'app' AND name = ?1",
        "Oscar",
      ),
    ).toBe(1);

    const replay = await exchangeAs(code);

    expect(replay.status).toBe(401);
  });

  it("rejects an unknown code and a malformed body", async () => {
    expect((await exchangeAs("not-a-real-code")).status).toBe(401);

    const malformed = await appFetch("/auth/app/exchange", {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ code: "" }),
    });

    expect(malformed.status).toBe(400);
  });
});

describe("app login rejection", () => {
  it("rejects a code after 60 seconds", async () => {
    const code = handoffCode(await driveAppLogin("app-expired"));

    await env.DB.prepare("UPDATE login_handoffs SET expires_at = '2000-01-01T00:00:00.000Z'").run();

    expect((await exchangeAs(code)).status).toBe(401);
  });

  it("keeps the browser login on the session cookie", async () => {
    const start = await appFetch("/auth/oidc/test/start?client=web");

    expect(start.status).toBe(302);
    expect((await appFetch("/auth/oidc/test/start?client=desktop")).status).toBe(404);
  });
});
