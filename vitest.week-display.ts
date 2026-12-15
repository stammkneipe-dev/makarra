import { execFileSync } from "node:child_process";
import { readdirSync, readFileSync } from "node:fs";
import { resolve } from "node:path";

interface SourceFile {
  readonly file: string;
  readonly source: string;
}

/** Production Kotlin, so a new `strengthSessions/target` interpolation fails the week check. */
export function kotlinMainSources(dir: string, prefix: string): readonly SourceFile[] {
  const sources: SourceFile[] = [];

  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (entry.name === "build" || entry.name === ".gradle") continue;

    const full = resolve(dir, entry.name);
    const rel = prefix + "/" + entry.name;

    if (entry.isDirectory()) sources.push(...kotlinMainSources(full, rel));
    else if (rel.includes("/src/main/") && entry.name.endsWith(".kt"))
      sources.push({ file: rel, source: readFileSync(full, "utf8") });
  }

  return sources;
}

function shownSource(commit: string, file: string): SourceFile {
  return { file, source: execFileSync("git", ["show", commit + ":" + file], { encoding: "utf8" }) };
}

/**
 * ea0518d7 shipped the home widget with last week's count and no Monday.
 * d6b4be87 did the same for the watch tile.
 */
export function weekDisplayHistory(): readonly SourceFile[] {
  return [
    shownSource(
      "ea0518d7c331589e5eaf910f1f21381180e53015",
      "android/app/src/main/kotlin/dev/stammkneipe/makarra/widget/WeekWidget.kt",
    ),
    shownSource(
      "d6b4be8798c6c8207bb02f16553655f0926b11a0",
      "android/wear/src/main/kotlin/dev/stammkneipe/makarra/wear/tile/MakarraTileService.kt",
    ),
  ];
}
