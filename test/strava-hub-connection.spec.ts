import { beforeEach, describe, expect, it } from "vitest";
import {
  configureHub,
  connectionOf,
  HUB_SECRET,
  hubConnection,
  hubFetch,
  hubPreview,
  hubRequestBody,
  hubRequest,
  hubState,
  hubUser,
  resetHub,
} from "./strava-hub-flow";
import { resetStrava, stravaState } from "./strava-flow";

beforeEach(async () => {
  await resetHub();
  await resetStrava();
});

describe("shared strava hub connection", () => {
  it("reports connected and disconnected from the hub", async () => {
    const user = await hubUser("hub-status");
    const first = await hubConnection({}, user.token);

    expect(first.status).toBe(200);

    const body = await connectionOf(first);

    expect(body).toEqual({ enabled: true, connected: true, connected_at: null, scope: null });
    expect(JSON.stringify(body)).not.toContain("4242");
    expect(JSON.stringify(body)).not.toContain(HUB_SECRET);

    const request = await hubRequest("/v1/status");

    expect(request.authorization).toBe("Bearer " + HUB_SECRET);
    expect(await hubRequestBody("/v1/status")).toEqual({ subject: user.orySubject });

    await configureHub({ connected: 0 });

    expect(await connectionOf(await hubConnection({}, user.token))).toEqual({
      enabled: true,
      connected: false,
      connected_at: null,
      scope: null,
    });
  });
});

describe("shared strava hub disabled users", () => {
  it("disables the integration for a user without an Ory link", async () => {
    const user = await hubUser("hub-unlinked", { link: false });
    const response = await hubConnection({}, user.token);

    expect(response.status).toBe(200);
    expect(await connectionOf(response)).toEqual({
      enabled: false,
      connected: false,
      connected_at: null,
      scope: null,
    });

    const connect = await hubFetch({}, "/strava/connect", {
      headers: { Cookie: user.session },
    });

    expect(connect.status).toBe(404);
    expect(await hubPreview({}, user.token, "none")).toHaveProperty("status", 404);
    expect((await hubState()).requests).toHaveLength(0);
    expect((await stravaState()).tokenCalls).toBe(0);
  });

  it("ignores an Ory link from another issuer", async () => {
    const user = await hubUser("hub-wrong-issuer", { issuer: "http://127.0.0.1:8790" });

    expect((await connectionOf(await hubConnection({}, user.token))).enabled).toBe(false);
    expect((await hubState()).requests).toHaveLength(0);
  });

  it("fails closed on partial hub config even with legacy values", async () => {
    const user = await hubUser("hub-partial");
    const vars = { STRAVA_HUB_SECRET: "" };

    expect((await connectionOf(await hubConnection(vars, user.token))).enabled).toBe(false);

    const connect = await hubFetch(vars, "/strava/connect", {
      headers: { Cookie: user.session },
    });

    expect(connect.status).toBe(404);
    expect((await hubState()).requests).toHaveLength(0);
    expect((await stravaState()).tokenCalls).toBe(0);
  });
});

describe("shared strava hub config", () => {
  it("rejects a short secret and non-loopback http", async () => {
    const user = await hubUser("hub-config-bad");
    const shortSecret = { STRAVA_HUB_SECRET: "short" };
    const plainHttp = { STRAVA_HUB_URL: "http://strava-hub.test" };

    expect((await connectionOf(await hubConnection(shortSecret, user.token))).enabled).toBe(false);
    expect((await connectionOf(await hubConnection(plainHttp, user.token))).enabled).toBe(false);
  });

  it("accepts an HTTP loopback hub URL for tests", async () => {
    const user = await hubUser("hub-config-loopback");
    const vars = { STRAVA_HUB_URL: "http://127.0.0.1:8791" };
    const body = await connectionOf(await hubConnection(vars, user.token));

    expect(body).toMatchObject({ enabled: true, connected: true });
  });
});

describe("shared strava hub start", () => {
  it.each(["ios", "android"])("preserves the %s app callback", async (client) => {
    const user = await hubUser("hub-start-" + client);

    const response = await hubFetch({}, "/strava/connect?client=" + client, {
      headers: { Cookie: user.session },
    });

    expect(response.status).toBe(302);
    expect(await hubRequestBody("/v1/start")).toEqual({ subject: user.orySubject, native: true });
  });

  it("redirects to the hub authorization url without a callback cookie", async () => {
    const user = await hubUser("hub-start");

    const response = await hubFetch({}, "/strava/connect", {
      headers: { Cookie: user.session },
    });

    expect(response.status).toBe(302);
    expect(response.headers.get("location")).toBe(
      "https://strava-hub.test/connect?ticket=test-ticket",
    );
    expect(response.headers.getSetCookie()).toEqual([]);

    const request = await hubRequest("/v1/start");

    expect(request.authorization).toBe("Bearer " + HUB_SECRET);
    expect(await hubRequestBody("/v1/start")).toEqual({ subject: user.orySubject });
  });
});

describe("shared strava hub start refusals", () => {
  it("refuses an authorization url from another origin", async () => {
    const user = await hubUser("hub-start-evil");

    await configureHub({ authorizationUrl: "https://evil.example/connect?ticket=abc" });

    const response = await hubFetch({}, "/strava/connect", {
      headers: { Cookie: user.session },
    });

    expect(response.status).toBe(502);
    expect(response.headers.get("location")).toBeNull();
  });

  it("has no callback route in hub mode", async () => {
    const user = await hubUser("hub-start-callback");

    const response = await hubFetch({}, "/strava/callback?state=x&code=y", {
      headers: { Cookie: user.session },
    });

    expect(response.status).toBe(404);
  });
});
