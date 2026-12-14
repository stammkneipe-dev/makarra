import { describe, expect, it } from "vitest";

import {
  CLIENT_PLATFORMS,
  compareVersions,
  evaluateClient,
  parseClientVersion,
  parseVersionGate,
} from "../src/domain/client-version";

describe("parseClientVersion", () => {
  it("reads every platform with its version and build", () => {
    for (const platform of CLIENT_PLATFORMS) {
      expect(parseClientVersion(`${platform}/1.2.3 (45)`)).toEqual({
        kind: "known",
        platform,
        version: "1.2.3",
        build: "45",
      });
    }
  });

  it("accepts a missing build and surrounding spaces", () => {
    expect(parseClientVersion("  ios/1.1 ")).toEqual({
      kind: "known",
      platform: "ios",
      version: "1.1",
      build: "",
    });
  });

  it("is unknown for absent or malformed headers", () => {
    for (const header of [
      undefined,
      null,
      "",
      "ios",
      "ios/",
      "ios/1.1 (1) extra",
      "desktop/1.1 (1)",
      "ios/1.1-beta (1)",
      "ios/one (1)",
    ]) {
      expect(parseClientVersion(header)).toEqual({ kind: "unknown" });
    }
  });
});

describe("compareVersions", () => {
  it("orders numerically, not lexically", () => {
    expect(compareVersions("1.9", "1.10")).toBeLessThan(0);
    expect(compareVersions("1.10", "1.9")).toBeGreaterThan(0);
  });

  it("treats missing parts as zero", () => {
    expect(compareVersions("1.2", "1.2.0")).toBe(0);
    expect(compareVersions("1.2.1", "1.2")).toBeGreaterThan(0);
  });
});

describe("parseVersionGate", () => {
  it("reads a minimum and an optional store per platform", () => {
    const gate = parseVersionGate(
      '{"ios":{"minimum":"1.2","store":"https://testflight.example/join"},"android":{"minimum":"0.2.0"}}',
    );

    expect(gate.get("ios")).toEqual({
      minimum: "1.2",
      storeUrl: "https://testflight.example/join",
    });
    expect(gate.get("android")).toEqual({ minimum: "0.2.0" });
    expect(gate.get("watchos")).toBeUndefined();
  });

  it("enforces nothing for absent, empty, or malformed config", () => {
    for (const raw of [
      undefined,
      "",
      "not json",
      "[]",
      '"ios"',
      '{"ios":{"minimum":"beta"}}',
      '{"ios":{"store":"https://example"}}',
      '{"windows":{"minimum":"1.0"}}',
    ]) {
      expect(parseVersionGate(raw).size).toBe(0);
    }
  });

  it("keeps valid platforms when another entry is invalid", () => {
    const gate = parseVersionGate('{"ios":{"minimum":"1.2"},"android":{"minimum":"oops"}}');

    expect([...gate.keys()]).toEqual(["ios"]);
  });
});

describe("evaluateClient", () => {
  const gate = parseVersionGate(
    '{"ios":{"minimum":"1.2","store":"https://apps.example/ios"},"android":{"minimum":"0.2.0"}}',
  );

  const ios = parseClientVersion("ios/1.2 (7)");

  it("passes at the minimum and above it", () => {
    expect(evaluateClient(ios, gate)).toEqual({ kind: "pass" });
    expect(evaluateClient(parseClientVersion("ios/1.3 (7)"), gate)).toEqual({ kind: "pass" });
  });

  it("is outdated below the minimum, with the store link", () => {
    expect(evaluateClient(parseClientVersion("ios/1.1.9 (7)"), gate)).toEqual({
      kind: "outdated",
      platform: "ios",
      minimum: "1.2",
      storeUrl: "https://apps.example/ios",
    });
  });

  it("is outdated per platform, without a store link when none is configured", () => {
    expect(evaluateClient(parseClientVersion("android/0.1.0 (3)"), gate)).toEqual({
      kind: "outdated",
      platform: "android",
      minimum: "0.2.0",
    });
  });

  it("passes for an unknown client, an unconfigured platform, or an empty gate", () => {
    expect(evaluateClient({ kind: "unknown" }, gate)).toEqual({ kind: "pass" });
    expect(evaluateClient(parseClientVersion("wearos/0.0.1 (1)"), gate)).toEqual({ kind: "pass" });
    expect(evaluateClient(parseClientVersion("ios/0.0.1 (1)"), parseVersionGate())).toEqual({
      kind: "pass",
    });
  });
});
