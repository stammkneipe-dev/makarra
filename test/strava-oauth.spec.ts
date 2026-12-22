import { env } from "cloudflare:workers";
import { beforeEach, describe, expect, it } from "vitest";
import { z } from "zod";
import { appFetch, cookieOf, loginSessionCookie, userIdOf } from "./auth-flow";
import { connectStrava, resetStrava, stravaState, STRAVA_HOST } from "./strava-flow";

const StoredTokensSchema = z.object({
  access_token: z.string(),
  refresh_token: z.string(),
  scope: z.string(),
});

type StoredTokens = z.infer<typeof StoredTokensSchema>;

async function storedTokens(subject: string): Promise<StoredTokens | null> {
  const row = await env.DB.prepare(
    "SELECT access_token, refresh_token, scope FROM strava_connections WHERE user_id = ?1",
  )
    .bind(await userIdOf(subject))
    .first();

  return row === null ? null : StoredTokensSchema.parse(row);
}

/** The stored pair of a successful connect; throws if the row is missing. */
async function requireStoredTokens(subject: string): Promise<StoredTokens> {
  return StoredTokensSchema.parse(await storedTokens(subject));
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- the runtime Response is mutable and no readonly form exists.
function locationOf(response: Response): string {
  return response.headers.get("location") ?? "";
}

/** The state part of the ft_strava cookie, which is state.client. */
function stateOf(cookie: string): string {
  const value = cookie.split("=")[1] ?? "";

  return value.split(".")[0] ?? "";
}

/** Starts the browser flow and returns the authorize URL and the state cookie. */
async function startConnect(subject: string) {
  const session = await loginSessionCookie({ subject, email: subject + "@example.com" });
  const start = await appFetch("/strava/connect", { headers: { Cookie: session } });

  return {
    session,
    authorize: locationOf(start),
    stateCookie: cookieOf(start.headers.getSetCookie(), "ft_strava"),
  };
}

/** Follows the authorize redirect to the callback and sends it with the state cookie. */
async function driveCallback(input: {
  readonly session: string;
  readonly authorize: string;
  readonly stateCookie: string;
}): Promise<Response> {
  const provider = await fetch(input.authorize, { redirect: "manual" });

  return appFetch(locationOf(provider), {
    headers: { Cookie: input.session + "; " + input.stateCookie },
  });
}

beforeEach(async () => {
  await resetStrava();
});

describe("strava connect request", () => {
  it("asks for activity:write only and redirects to Strava", async () => {
    const { authorize, stateCookie } = await startConnect("strava-connect");
    const url = new URL(authorize);

    expect(url.host).toBe("www.strava.com");
    expect(url.searchParams.get("scope")).toBe("activity:write");
    expect(url.searchParams.get("response_type")).toBe("code");
    expect(url.searchParams.get("redirect_uri")).toBe("http://localhost:8787/strava/callback");
    expect(url.searchParams.get("state")).toBe(stateOf(stateCookie));
  });

  it("stores encrypted tokens after the callback", async () => {
    const flow = await startConnect("strava-stored");
    const callback = await driveCallback(flow);

    expect(locationOf(callback)).toBe("/dashboard?strava=connected#konto");

    const stored = await requireStoredTokens("strava-stored");

    expect(stored.scope).toBe("activity:write");
    expect(stored.access_token.startsWith("v1.")).toBe(true);
    expect(stored.refresh_token.startsWith("v1.")).toBe(true);
    expect(stored.access_token).not.toContain("access-");
  });
});

describe("strava callback state", () => {
  it("rejects a replayed state and keeps the first connection", async () => {
    const flow = await startConnect("strava-replay");
    await driveCallback(flow);
    const replay = await driveCallback(flow);

    expect(locationOf(replay)).toBe("/dashboard?strava=invalid_state#konto");
    expect(await storedTokens("strava-replay")).not.toBeNull();
  });

  it("rejects a callback without the state cookie", async () => {
    const { session, authorize } = await startConnect("strava-no-cookie");
    const provider = await fetch(authorize, { redirect: "manual" });
    const callback = await appFetch(locationOf(provider), { headers: { Cookie: session } });

    expect(locationOf(callback)).toBe("/dashboard?strava=invalid_state#konto");
    expect(await storedTokens("strava-no-cookie")).toBeNull();
  });

  it("binds the state to the user who started it", async () => {
    const flow = await startConnect("strava-owner");

    const other = await loginSessionCookie({
      subject: "strava-other",
      email: "strava-other@example.com",
    });

    const provider = await fetch(flow.authorize, { redirect: "manual" });

    const callback = await appFetch(locationOf(provider), {
      headers: { Cookie: other + "; " + flow.stateCookie },
    });

    expect(locationOf(callback)).toBe("/dashboard?strava=invalid_state#konto");
    expect(await storedTokens("strava-owner")).toBeNull();
  });
});

describe("strava callback refusals", () => {
  it("rejects an expired state", async () => {
    const flow = await startConnect("strava-expired");

    await env.DB.prepare(
      "UPDATE strava_oauth_transactions SET expires_at = '2000-01-01T00:00:00.000Z' WHERE user_id = ?1",
    )
      .bind(await userIdOf("strava-expired"))
      .run();

    const callback = await driveCallback(flow);

    expect(locationOf(callback)).toBe("/dashboard?strava=invalid_state#konto");
    expect(await storedTokens("strava-expired")).toBeNull();
  });

  it("refuses a grant without activity:write", async () => {
    const flow = await startConnect("strava-scope");
    const url = new URL(flow.authorize);

    url.searchParams.set("scope", "read");

    const provider = await fetch(url, { redirect: "manual" });

    const callback = await appFetch(locationOf(provider), {
      headers: { Cookie: flow.session + "; " + flow.stateCookie },
    });

    expect(locationOf(callback)).toBe("/dashboard?strava=scope_missing#konto");
    expect(await storedTokens("strava-scope")).toBeNull();
  });
});

describe("strava authorization answers", () => {
  it("reports a denied authorization", async () => {
    const flow = await startConnect("strava-deny");
    const url = new URL(flow.authorize);

    url.searchParams.set("deny", "1");

    const provider = await fetch(url, { redirect: "manual" });

    const callback = await appFetch(locationOf(provider), {
      headers: { Cookie: flow.session + "; " + flow.stateCookie },
    });

    expect(locationOf(callback)).toBe("/dashboard?strava=denied#konto");
    expect(await storedTokens("strava-deny")).toBeNull();
  });

  it("returns to the app scheme for an app client", async () => {
    const session = await loginSessionCookie({
      subject: "strava-app",
      email: "strava-app@example.com",
    });

    const start = await appFetch("/strava/connect?client=ios", { headers: { Cookie: session } });

    const callback = await driveCallback({
      session,
      authorize: locationOf(start),
      stateCookie: cookieOf(start.headers.getSetCookie(), "ft_strava"),
    });

    expect(locationOf(callback)).toBe("makarra://strava/connected?status=connected");
  });
});

describe("strava disconnect", () => {
  it("revokes and deletes the connection", async () => {
    const { session } = await connectStrava("strava-disconnect");

    expect((await stravaState()).tokens).toHaveLength(1);

    const response = await appFetch("/strava/disconnect", {
      method: "POST",
      headers: { Cookie: session },
    });

    expect(locationOf(response)).toBe("/dashboard?strava=disconnected#konto");
    expect(await storedTokens("strava-disconnect")).toBeNull();

    const after = await stravaState();

    expect(after.tokens).toHaveLength(0);
    expect(after.revoked).toHaveLength(1);
  });

  it("never proxies the Strava authorize page", async () => {
    const session = await loginSessionCookie({
      subject: "strava-redirect",
      email: "strava-redirect@example.com",
    });

    const start = await appFetch("/strava/connect", { headers: { Cookie: session } });

    expect(locationOf(start).startsWith(STRAVA_HOST)).toBe(true);
  });
});
