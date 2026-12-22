import { describe, expect, it } from "vitest";
import { stravaConfig } from "../src/strava-config";
import type { StravaConfig } from "../src/strava-config";
import { decryptStravaToken, encryptStravaToken } from "../src/strava-crypto";

const CONFIG: StravaConfig = {
  clientId: "test-client",
  clientSecret: "test-secret",
  tokenKey: "test-token-key",
  redirectUri: null,
};

const OTHER_KEY: StravaConfig = { ...CONFIG, tokenKey: "another-token-key" };

/** Changes the first character of the ciphertext so the GCM tag no longer matches. */
function tamperedValue(stored: string): string {
  const parts = stored.split(".");
  const ciphertext = parts[2] ?? "";
  const changed = (ciphertext.startsWith("A") ? "B" : "A") + ciphertext.slice(1);

  return [parts[0], parts[1], changed].join(".");
}

describe("strava token storage", () => {
  it("round-trips a token and never stores it as plaintext", async () => {
    const stored = await encryptStravaToken(CONFIG, "access-secret-value");

    expect(stored.startsWith("v1.")).toBe(true);
    expect(stored).not.toContain("access-secret-value");
    expect(await decryptStravaToken(CONFIG, stored)).toBe("access-secret-value");
  });

  it("uses a fresh IV, so the same token stores differently", async () => {
    const first = await encryptStravaToken(CONFIG, "same");
    const second = await encryptStravaToken(CONFIG, "same");

    expect(first).not.toBe(second);
    expect(await decryptStravaToken(CONFIG, second)).toBe("same");
  });

  it("refuses a tampered value, a foreign key, and a malformed value", async () => {
    const stored = await encryptStravaToken(CONFIG, "secret");
    const tampered = tamperedValue(stored);

    expect(await decryptStravaToken(CONFIG, tampered)).toBeUndefined();
    expect(await decryptStravaToken(OTHER_KEY, stored)).toBeUndefined();
    expect(await decryptStravaToken(CONFIG, "v1.not-base64")).toBeUndefined();
    expect(await decryptStravaToken(CONFIG, "plain")).toBeUndefined();
  });

  it("needs the token key, so a token is never stored under a weaker key", async () => {
    const stored = await encryptStravaToken(CONFIG, "secret");

    expect(await decryptStravaToken(OTHER_KEY, stored)).toBeUndefined();
  });
});

describe("strava feature flag", () => {
  it("is off until client id, secret and token key are all set", () => {
    const full = {
      STRAVA_CLIENT_ID: "id",
      STRAVA_CLIENT_SECRET: "secret",
      STRAVA_TOKEN_KEY: "key",
    };

    expect(stravaConfig({})).toBeUndefined();
    expect(stravaConfig({ STRAVA_CLIENT_ID: "id" })).toBeUndefined();
    expect(
      stravaConfig({ STRAVA_CLIENT_ID: "id", STRAVA_CLIENT_SECRET: "secret" }),
    ).toBeUndefined();
    expect(
      stravaConfig({
        STRAVA_CLIENT_ID: "id",
        STRAVA_CLIENT_SECRET: "secret",
        STRAVA_TOKEN_KEY: "",
      }),
    ).toBeUndefined();
    expect(stravaConfig({ ...full, STRAVA_CLIENT_ID: "" })).toBeUndefined();
    expect(stravaConfig(full)).toMatchObject({
      clientId: "id",
      clientSecret: "secret",
      tokenKey: "key",
      redirectUri: null,
    });
  });

  it("keeps an empty optional redirect as absent", () => {
    expect(
      stravaConfig({
        STRAVA_CLIENT_ID: "id",
        STRAVA_CLIENT_SECRET: "secret",
        STRAVA_TOKEN_KEY: "key",
        STRAVA_REDIRECT_URI: "",
      }),
    ).toMatchObject({ redirectUri: null });
  });
});
