import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const BANG = /!!/u;

const PHONE_WATCH_LINK_TEST =
  "android/app/src/test/kotlin/dev/stammkneipe/makarra/wear/PhoneWatchLinkTest.kt";

const SHARE_BITMAP = "android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/share/ShareBitmap.kt";

type SourceFile = { readonly file: string; readonly source: string };

/** Code before an end-of-line comment. A `//` or block-comment line is not a use. */
function codeOf(line: string): string {
  const marker = line.indexOf("//");
  const code = marker === -1 ? line : line.slice(0, marker);
  const trimmed = code.trim();

  if (trimmed.startsWith("*") || trimmed.startsWith("/*")) return "";

  return code;
}

function bangLines(sources: readonly SourceFile[]): string[] {
  const hits: string[] = [];

  for (const { file, source } of sources)
    for (const [index, line] of source.split("\n").entries())
      if (BANG.test(codeOf(line))) hits.push(file + ":" + String(index + 1));

  return hits;
}

describe("Kotlin non-null assertions are banned", () => {
  it("does not use !! in Android sources", () => {
    expect(
      bangLines(env.TEST_KOTLIN_SOURCES),
      "Do not use !!. Bind the value with a null check (checkNotNull, or a structure where the type is already non-null). docs/android/PLAN.md section 12.",
    ).toEqual([]);
  });

  it("shrunk: flags the watch sync tests and the share bitmap", () => {
    expect(
      bangLines(env.TEST_KOTLIN_BANG_HISTORY),
      "Do not use !!. Bind the value with a null check (checkNotNull, or a structure where the type is already non-null). docs/android/PLAN.md section 12.",
    ).toEqual([
      PHONE_WATCH_LINK_TEST + ":126",
      PHONE_WATCH_LINK_TEST + ":148",
      PHONE_WATCH_LINK_TEST + ":170",
      PHONE_WATCH_LINK_TEST + ":176",
      PHONE_WATCH_LINK_TEST + ":232",
      SHARE_BITMAP + ":113",
    ]);
  });
});
