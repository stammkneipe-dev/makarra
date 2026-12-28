import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

const PAYLOAD_DECL = /\bval\s+PAYLOAD_KEY\b/gu;
const OWN_JSON = /\bJson\s*\{/u;

const WATCH_WIRE = "android/core/model/src/main/kotlin/dev/stammkneipe/makarra/model/WatchWire.kt";
const WATCH_TILE = "android/core/model/src/main/kotlin/dev/stammkneipe/makarra/model/WatchTile.kt";

type SourceFile = { readonly file: string; readonly source: string };

function filesMatching(sources: readonly SourceFile[], pattern: Readonly<RegExp>): string[] {
  const files: string[] = [];

  for (const { file, source } of sources) {
    files.push(...Array.from(source.matchAll(pattern), () => file));
  }

  return files.toSorted();
}

function sourceOf(sources: readonly SourceFile[], file: string): string {
  for (const entry of sources) if (entry.file === file) return entry.source;

  return "";
}

describe("watch Data Layer payload key has one owner", () => {
  it("declares PAYLOAD_KEY only on WatchPaths", () => {
    expect(
      filesMatching(env.TEST_KOTLIN_SOURCES, PAYLOAD_DECL),
      "Declare the Data Layer payload key once, as WatchPaths.PAYLOAD_KEY in WatchWire.kt. Readers and writers use that constant so a snapshot, week, or outbox item cannot be written under a drifted key.",
    ).toEqual([WATCH_WIRE]);
    expect(sourceOf(env.TEST_KOTLIN_SOURCES, WATCH_WIRE)).toMatch(
      /object\s+WatchPaths\s*\{[^}]*\bconst\s+val\s+PAYLOAD_KEY\s*=\s*"payload"/u,
    );
  });

  it("counts duplicate keys even within the same file", () => {
    const source = 'object A { const val PAYLOAD_KEY = "x" }\nobject B { val PAYLOAD_KEY = "y" }';

    expect(filesMatching([{ file: WATCH_WIRE, source }], PAYLOAD_DECL)).toEqual([
      WATCH_WIRE,
      WATCH_WIRE,
    ]);
  });

  it("shrunk: flags the three PAYLOAD_KEY copies before 9472ded6", () => {
    expect(
      filesMatching(
        [
          {
            file: "android/core/model/src/main/kotlin/dev/stammkneipe/makarra/model/WatchWire.kt",
            source: 'const val PAYLOAD_KEY = "payload"',
          },
          {
            file: "android/wear/src/main/kotlin/dev/stammkneipe/makarra/wear/WatchOutbox.kt",
            source: 'const val PAYLOAD_KEY = "payload"',
          },
          {
            file: "android/app/src/main/kotlin/dev/stammkneipe/makarra/wear/PhoneWatchLink.kt",
            source: 'const val PAYLOAD_KEY = "payload"',
          },
        ],
        PAYLOAD_DECL,
      ),
    ).toEqual([
      "android/app/src/main/kotlin/dev/stammkneipe/makarra/wear/PhoneWatchLink.kt",
      "android/core/model/src/main/kotlin/dev/stammkneipe/makarra/model/WatchWire.kt",
      "android/wear/src/main/kotlin/dev/stammkneipe/makarra/wear/WatchOutbox.kt",
    ]);
  });
});

describe("watch week codec uses WatchWire.json", () => {
  it("keeps WatchWeekWire on WatchWire.json", () => {
    const tile = sourceOf(env.TEST_KOTLIN_SOURCES, WATCH_TILE);

    expect(
      tile.includes("WatchWire.json"),
      "WatchWeekWire must encode and decode with WatchWire.json so ignoreUnknownKeys and encodeDefaults cannot drift from the snapshot codec.",
    ).toBe(true);
    expect(
      OWN_JSON.test(tile),
      "Do not build a second Json { } in WatchTile.kt. WatchWeekWire shares WatchWire.json.",
    ).toBe(false);
  });

  it("shrunk: flags WatchWeekWire building its own Json before 9472ded6", () => {
    const historical =
      "object WatchWeekWire {\n    private val json =\n        Json {\n            ignoreUnknownKeys = true\n            encodeDefaults = true\n        }\n}\n";

    expect(historical.includes("WatchWire.json")).toBe(false);
    expect(OWN_JSON.test(historical)).toBe(true);
  });
});
