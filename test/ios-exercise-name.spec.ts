import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

function swiftMatches(pattern: Readonly<RegExp>): string[] {
  const hits: string[] = [];

  for (const { path, source } of env.TEST_IOS_SWIFT_SOURCES)
    if (pattern.test(source)) hits.push(path);

  return hits.toSorted();
}

describe("iOS exercise display name single owner (ADR-019)", () => {
  it("never falls back directly to nameDE or exerciseNameDE outside ExerciseName.shown", () => {
    expect(
      swiftMatches(/\?\?\s*(?:exerciseNameDE|nameDE)\b/u),
      "Route exercise display names through ExerciseName.shown(display:german:english:) so German nameDE is not shown in English or Spanish.",
    ).toEqual([]);
  });

  it("never guards an English subtitle on nameDE instead of displayName", () => {
    expect(
      swiftMatches(/\bnameDE\s*!=/u),
      "Compare displayName != name (or ExerciseName.englishSubtitle) so English users do not see the English name twice.",
    ).toEqual([]);
  });

  it("resolves the app language only in ExerciseName", () => {
    expect(
      swiftMatches(/\bpreferredLocalizations\b/u),
      "Read the app language from ExerciseName.appLanguage. Do not call Bundle.main.preferredLocalizations anywhere else.",
    ).toEqual(["ios/Makarra/Models/ExerciseName.swift"]);
  });
});
