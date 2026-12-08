import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import { talosKeySchema } from "../src/talos";
import { appFetch, cookieOf, rowCount, userIdOf } from "./auth-flow";
import { driveAppLogin, exchange, handoffCode } from "./app-login-flow";
import { setGateDown } from "./gate-flow";
import { identityGate } from "../src/identity-gate";
import { listTalosKeys } from "../src/talos";

const KeyExchangeSchema = z.strictObject({ token: talosKeySchema });
const LegacyExchangeSchema = z.strictObject({ token: z.string().regex(/^ft_[A-Za-z0-9_-]{43}$/u) });

async function keyNames(subject: string): Promise<string[]> {
  const keys = await listTalosKeys(identityGate(env), await userIdOf(subject));

  expect(keys.kind).toBe("ok");

  return keys.kind === "ok" ? keys.value.map((key) => key.name) : [];
}

describe("android app login", () => {
  it("hands android a one-time code instead of a session cookie", async () => {
    const callback = await driveAppLogin("android-handoff", "android");

    expect(callback.status).toBe(302);
    expect(cookieOf(callback.headers.getSetCookie(), "ft_session")).toBe("");
    expect(handoffCode(callback).length).toBeGreaterThan(20);
  });

  it("exchanges the code once for an stk key that reaches the api", async () => {
    const code = handoffCode(await driveAppLogin("android-exchange", "android"));
    const first = await exchange(code, "Pixel 9");

    expect(first.status).toBe(200);
    expect(first.headers.get("cache-control")).toBe("no-store");

    const { token } = KeyExchangeSchema.parse(await first.json());

    const profile = await appFetch("/api/profile", {
      headers: { Authorization: "Bearer " + token },
    });

    expect(profile.status).toBe(200);
    expect(await keyNames("android-exchange")).toEqual(["Pixel 9"]);
    expect(await rowCount("SELECT count(*) AS n FROM api_tokens WHERE name = ?1", "Pixel 9")).toBe(
      0,
    );
    expect((await exchange(code, "Pixel 9")).status).toBe(401);
  });
});

describe("android app login exchange", () => {
  it("names the key Android without a device name", async () => {
    const code = handoffCode(await driveAppLogin("android-default-name", "android"));

    expect((await exchange(code)).status).toBe(200);
    expect(await keyNames("android-default-name")).toEqual(["Android"]);
  });
});

describe("android app login rejection", () => {
  it("answers 503 while the gate is down and spends the code", async () => {
    const code = handoffCode(await driveAppLogin("android-gate-down", "android"));
    const userId = await userIdOf("android-gate-down");

    await setGateDown(userId, true);
    const down = await exchange(code);
    await setGateDown(userId, false);

    expect(down.status).toBe(503);
    expect(down.headers.get("cache-control")).toBe("no-store");
    expect((await exchange(code)).status).toBe(401);
  });

  it("rejects an expired android code", async () => {
    const code = handoffCode(await driveAppLogin("android-expired", "android"));

    await env.DB.prepare("UPDATE login_handoffs SET expires_at = '2000-01-01T00:00:00.000Z'").run();

    expect((await exchange(code)).status).toBe(401);
  });

  it("keeps an unknown provider a 404 for android", async () => {
    expect((await appFetch("/auth/oidc/nope/start?client=android")).status).toBe(404);
  });
});

describe("ios app login next to android", () => {
  it("still gets an ft_ token named iPhone by default", async () => {
    const code = handoffCode(await driveAppLogin("ios-default-name"));
    const response = await exchange(code);

    expect(response.status).toBe(200);
    expect(LegacyExchangeSchema.safeParse(await response.json()).success).toBe(true);
    expect(
      await rowCount(
        "SELECT count(*) AS n FROM api_tokens WHERE source = 'app' AND user_id = ?1",
        await userIdOf("ios-default-name"),
      ),
    ).toBe(1);
    expect(await keyNames("ios-default-name")).toEqual([]);
  });
});
