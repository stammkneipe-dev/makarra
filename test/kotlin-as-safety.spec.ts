import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const CAST = /\bas\s+(?:\w+\.)*[A-Z][\w.]*/u;
const SAFETY = /\/\/\s*SAFETY:\s*\S/u;

type SourceFile = { readonly file: string; readonly source: string };

function codeOf(line: string): string {
  const withoutStrings = line.replaceAll(/"(?:[^"\\]|\\.)*"/gu, '""');
  const marker = withoutStrings.indexOf("//");
  const code = marker === -1 ? withoutStrings : withoutStrings.slice(0, marker);
  const trimmed = code.trim();

  if (trimmed.startsWith("*") || trimmed.startsWith("/*")) return "";

  return code;
}

/** Walk back through the same statement so a proxy cast can keep SAFETY above the call. */
function statementHasSafety(lines: readonly string[], index: number): boolean {
  if (SAFETY.test(lines[index] ?? "")) return true;

  if (
    !codeOf(lines[index] ?? "")
      .trimStart()
      .startsWith("} as ")
  )
    return SAFETY.test(lines[index - 1] ?? "");

  for (let cursor = index - 1; cursor >= 0; cursor -= 1) {
    const line = lines[cursor] ?? "";

    if (line.trim() === "") return false;

    if (SAFETY.test(line)) return true;
  }

  return false;
}

function castHits(sources: readonly SourceFile[]): string[] {
  const hits: string[] = [];

  for (const { file, source } of sources) {
    const lines = source.split("\n");

    for (const [index, line] of lines.entries()) {
      const code = codeOf(line);

      if (code.trim().startsWith("import ")) continue;

      if (!CAST.test(code)) continue;

      if (statementHasSafety(lines, index)) continue;

      hits.push(file + ":" + String(index + 1));
    }
  }

  return hits;
}

describe("Kotlin as casts carry a SAFETY comment", () => {
  it("requires a // SAFETY: comment on the cast or earlier in the same statement", () => {
    expect(
      castHits(env.TEST_KOTLIN_SOURCES),
      "An `as` cast needs a // SAFETY: comment that says why it cannot fail, on the same line or the line above. Prefer a null check, `as?`, or requireJson. docs/android/PLAN.md section 12.",
    ).toEqual([]);
  });

  it("does not reuse a safety comment from a previous declaration", () => {
    const source =
      '// SAFETY: first is checked\nval x = first as X\nval y = read("https://example.org") as pkg.Y';

    expect(castHits([{ file: "F.kt", source }])).toEqual(["F.kt:3"]);
  });

  it("shrunk: flags HistoryScreen.kt:299 before 9472ded6", () => {
    expect(
      castHits([
        {
          file: "android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/tracking/HistoryScreen.kt",
          source: "thisWeek.sumOf { (it as Session.Bike).session.durationMin }\n",
        },
      ]),
    ).toEqual([
      "android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/tracking/HistoryScreen.kt:1",
    ]);
  });

  it("accepts a SAFETY comment and ignores as? and import aliases", () => {
    expect(
      castHits([
        {
          file: "Example.kt",
          source:
            "import dev.stammkneipe.makarra.model.PlanOrigin as ApiOrigin\n// SAFETY: the proxy is created for MakarraApi.\nval api = target as MakarraApi\nval ready = state as? Load.Ready\n",
        },
      ]),
    ).toEqual([]);
  });
});
