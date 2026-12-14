import { Hono } from "hono";
import { env } from "cloudflare:workers";
import { afterEach, describe, expect, it, vi } from "vitest";

import { createApp } from "../src/app";
import { clientVersionGate } from "../src/app-boundary";

type GateEnv = { Bindings: { CLIENT_VERSION_GATE: string } };

const GATE =
  '{"ios":{"minimum":"1.2","store":"https://apps.example/ios"},"android":{"minimum":"0.2.0"}}';

function probe(config: string, header?: string): Promise<Response> {
  const app = new Hono<GateEnv>();

  app.use(clientVersionGate());
  // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Hono owns the handler contract; its Context is mutable by design.
  app.get("/probe", (c) => c.json({ ok: true }));

  return app.request(
    "/probe",
    header === undefined ? {} : { headers: { "X-Makarra-Client": header } },
    { CLIENT_VERSION_GATE: config },
  );
}

afterEach(() => {
  vi.restoreAllMocks();
});

describe("clientVersionGate passing", () => {
  it("passes requests without the header, even with a minimum set", async () => {
    expect((await probe(GATE)).status).toBe(200);
  });

  it("passes an unparseable header", async () => {
    expect((await probe(GATE, "curl/8.0")).status).toBe(200);
  });

  it("passes at and above the minimum, per platform", async () => {
    const cases = [
      ["ios", "1.2"],
      ["ios", "1.10"],
      ["android", "0.2.0"],
      ["watchos", "0.0.1"],
      ["wearos", "0.0.1"],
    ] as const;

    const statuses = await Promise.all(
      cases.map(([platform, version]) => probe(GATE, `${platform}/${version} (1)`)),
    );

    // oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- Response is a platform type with mutable internals.
    expect(statuses.map((response) => response.status)).toEqual(cases.map(() => 200));
  });
});

describe("clientVersionGate refusing", () => {
  it("answers 426 with client_outdated below the minimum", async () => {
    const response = await probe(GATE, "ios/1.1.9 (7)");

    expect(response.status).toBe(426);
    expect(await response.json()).toEqual({
      error: {
        code: "client_outdated",
        message: "This app version is no longer supported. Please update.",
        details: {
          platform: "ios",
          minimum: "1.2",
          store_url: "https://apps.example/ios",
        },
      },
    });
  });

  it("leaves the store link out when none is configured", async () => {
    const response = await probe(GATE, "android/0.1.0 (3)");

    expect(response.status).toBe(426);
    expect(await response.json()).toMatchObject({
      error: { code: "client_outdated", details: { platform: "android", minimum: "0.2.0" } },
    });
  });

  it("logs platform, version, and build without a user", async () => {
    const log = vi.spyOn(console, "warn").mockImplementation(() => {});

    await probe(GATE, "android/0.1.0 (3)");

    expect(log).toHaveBeenCalledWith("client request", "android", "0.1.0", "3");
  });
});

describe("clientVersionGate config warnings", () => {
  it("warns once about an unusable config and still passes", async () => {
    const warn = vi.spyOn(console, "warn").mockImplementation(() => {});
    const raw = '{"ios":{"minimum":"not-a-version"}}';

    expect((await probe(raw, "ios/0.0.1 (1)")).status).toBe(200);
    expect((await probe(raw, "ios/0.0.1 (1)")).status).toBe(200);

    expect(warn.mock.calls).toEqual([
      ["client request", "ios", "0.0.1", "1"],
      ["client gate config ignored", "ios"],
      ["client request", "ios", "0.0.1", "1"],
    ]);
  });
});

describe("clientVersionGate in the real app", () => {
  it("is mounted on createApp, so an outdated call is refused", async () => {
    const gated = Object.assign({}, env, {
      CLIENT_VERSION_GATE: '{"ios":{"minimum":"9.9.9"}}',
    });

    const app = createApp();

    const outdated = await app.request(
      "/api/health",
      { headers: { "X-Makarra-Client": "ios/1.0 (1)" } },
      gated,
    );

    expect(outdated.status).toBe(426);
    expect((await app.request("/api/health", {}, gated)).status).toBe(200);
  });
});
