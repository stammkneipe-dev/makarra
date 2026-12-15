import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

/**
 * A stored week drawn as `strengthSessions/target`. The home widget and the watch tile both
 * shipped this and kept last Monday's count on screen until the next refresh.
 */
const RAW_WEEK_FRACTION = /\$\{[^}\n]*strengthSessions[^}\n]*\}\s*\/\s*\$\{[^}\n]*target[^}\n]*\}/u;

const WEEK_WIDGET = "android/app/src/main/kotlin/dev/stammkneipe/makarra/widget/WeekWidget.kt";
const WATCH_TILE = "android/core/model/src/main/kotlin/dev/stammkneipe/makarra/model/WatchTile.kt";
const WIDGET_SYNC = "android/app/src/main/kotlin/dev/stammkneipe/makarra/widget/WidgetSync.kt";

const SNAPSHOT_STORE =
  "android/app/src/main/kotlin/dev/stammkneipe/makarra/widget/WidgetSnapshotStore.kt";

type SourceFile = { readonly file: string; readonly source: string };

function lineHits(sources: readonly SourceFile[], pattern: Readonly<RegExp>): string[] {
  const hits: string[] = [];

  for (const { file, source } of sources)
    for (const [index, line] of source.split("\n").entries())
      if (pattern.test(line)) hits.push(file + ":" + String(index + 1));

  return hits;
}

function sourceOf(sources: readonly SourceFile[], file: string): string {
  for (const entry of sources) if (entry.file === file) return entry.source;

  return "";
}

describe("stored week counts roll over on Monday", () => {
  it("does not interpolate a stored strengthSessions/target", () => {
    expect(
      lineHits(env.TEST_KOTLIN_MAIN_SOURCES, RAW_WEEK_FRACTION),
      "Show a stored week through WeekDisplay.displayedSessions (the Berlin Monday from isoWeekStart). Do not interpolate strengthSessions/target; last week's count stays on screen after Monday until the next refresh.",
    ).toEqual([]);
  });

  it("rolls the widget and the tile through WeekDisplay and stores the Monday", () => {
    const sources = env.TEST_KOTLIN_MAIN_SOURCES;

    expect(sourceOf(sources, WEEK_WIDGET)).toContain("WeekDisplay.displayedSessions");
    expect(sourceOf(sources, WATCH_TILE)).toContain("WeekDisplay.displayedSessions");
    expect(sourceOf(sources, WIDGET_SYNC)).toContain("weekStart");
    expect(sourceOf(sources, SNAPSHOT_STORE)).toContain("week_start");
  });

  it("shrunk: flags the widget and the tile that showed last week's count", () => {
    expect(
      lineHits(env.TEST_WEEK_DISPLAY_HISTORY, RAW_WEEK_FRACTION),
      "Show a stored week through WeekDisplay.displayedSessions (the Berlin Monday from isoWeekStart). Do not interpolate strengthSessions/target; last week's count stays on screen after Monday until the next refresh.",
    ).toEqual([
      WEEK_WIDGET + ":32",
      "android/wear/src/main/kotlin/dev/stammkneipe/makarra/wear/tile/MakarraTileService.kt:170",
    ]);
  });
});
