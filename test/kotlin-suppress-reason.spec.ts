import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const SUPPRESS = /@(?:\w+:)?Suppress\b/u;
const SAME_LINE_REASON = /@(?:\w+:)?Suppress\b[^\n]*\/\/\s*\S/u;
const LINE_REASON = /^\s*\/\/\s*\S/u;

type SourceFile = { readonly file: string; readonly source: string };

function suppressHits(sources: readonly SourceFile[]): string[] {
  const hits: string[] = [];

  for (const { file, source } of sources) {
    const lines = source.split("\n");

    for (const [index, line] of lines.entries()) {
      if (!SUPPRESS.test(line.split("//")[0] ?? "")) continue;

      if (SAME_LINE_REASON.test(line)) continue;

      if (LINE_REASON.test(lines[index - 1] ?? "")) continue;

      hits.push(file + ":" + String(index + 1));
    }
  }

  return hits;
}

describe("Kotlin @Suppress carries a reason", () => {
  it("requires a // reason on the same line or the line above", () => {
    expect(
      suppressHits(env.TEST_KOTLIN_SOURCES),
      'Put a // reason on the same line as @Suppress, or on the line above. docs/android/PLAN.md section 12. Example: @Suppress("UNUSED_PARAMETER") // Keeps the play signature.',
    ).toEqual([]);
  });

  it("ignores comments and rejects detached explanations", () => {
    expect(
      suppressHits([
        { file: "F.kt", source: '// @Suppress example\n\n@file:Suppress("Unused")\n' },
      ]),
    ).toEqual(["F.kt:3"]);
  });

  it("shrunk: flags NoOpWatchTransport.kt:11 before 9472ded6", () => {
    expect(
      suppressHits([
        {
          file: "android/app/src/foss/kotlin/dev/stammkneipe/makarra/wear/NoOpWatchTransport.kt",
          source:
            '// Suppression: the signature must match the play flavor\'s, which builds a client from the context.\n\n/**\n * foss transport\n */\n@Suppress("UNUSED_PARAMETER")\nfun defaultWatchTransport() = Unit\n',
        },
      ]),
    ).toEqual(["android/app/src/foss/kotlin/dev/stammkneipe/makarra/wear/NoOpWatchTransport.kt:6"]);
  });

  it("accepts a same-line reason and a reason on the line above", () => {
    expect(
      suppressHits([
        {
          file: "Example.kt",
          source:
            '@Suppress("UNUSED_PARAMETER") // Keeps the play signature.\nfun f() = Unit\n\n// One override per route.\n@Suppress("TooManyFunctions")\nclass Api\n',
        },
      ]),
    ).toEqual([]);
  });
});
