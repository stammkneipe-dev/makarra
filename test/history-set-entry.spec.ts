import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const WEIGHT_CHARS = /\bWEIGHT_CHARS\b/u;

const HISTORY_ROWS =
  "android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/tracking/WorkoutEditSetRows.kt";

type SourceFile = { readonly file: string; readonly source: string };

function hits(sources: readonly SourceFile[], pattern: Readonly<RegExp>): string[] {
  const found: string[] = [];

  for (const { file, source } of sources)
    for (const [index, line] of source.split("\n").entries())
      if (pattern.test(line)) found.push(file + ":" + String(index + 1));

  return found;
}

function sourceOf(sources: readonly SourceFile[], file: string): string {
  for (const entry of sources) if (entry.file === file) return entry.source;

  return "";
}

describe("history set weight uses SetEntryInput", () => {
  it("does not keep a six-character weight buffer", () => {
    expect(
      hits(env.TEST_KOTLIN_SOURCES, WEIGHT_CHARS),
      "Shape a typed set weight with SetEntryInput.weightText (four whole digits, one separator, two decimals). Do not take(WEIGHT_CHARS): that accepted 123456 kg until #492, and the history editor still copied the six-character filter.",
    ).toEqual([]);
  });

  it("filters the history weight field through SetEntryInput.weightText", () => {
    expect(
      sourceOf(env.TEST_KOTLIN_SOURCES, HISTORY_ROWS).includes("SetEntryInput.weightText"),
      "The history WeightField must call SetEntryInput.weightText, the same shaper as the live set bar.",
    ).toBe(true);
  });

  it("shrunk: flags SetEntryInput.kt:13 at c948f828 and WorkoutEditSetRows.kt:237 on main before this change", () => {
    expect(
      hits(
        [
          {
            file: "android/core/model/src/main/kotlin/dev/stammkneipe/makarra/model/SetEntryInput.kt",
            source: "    private const val WEIGHT_CHARS = 6\n",
          },
          {
            file: HISTORY_ROWS,
            source: "private const val WEIGHT_CHARS = 6\n",
          },
        ],
        WEIGHT_CHARS,
      ),
    ).toEqual([
      "android/core/model/src/main/kotlin/dev/stammkneipe/makarra/model/SetEntryInput.kt:1",
      HISTORY_ROWS + ":1",
    ]);
  });
});
