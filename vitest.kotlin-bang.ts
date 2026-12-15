import { execFileSync } from "node:child_process";
import { readdirSync, readFileSync } from "node:fs";
import { resolve } from "node:path";

interface SourceFile {
  readonly file: string;
  readonly source: string;
}

/** Every Kotlin file, including tests. `!!` is banned in both (PLAN.md section 12). */
export function kotlinSources(dir: string, prefix: string): readonly SourceFile[] {
  const sources: SourceFile[] = [];

  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    if (entry.name === "build" || entry.name === ".gradle") continue;

    const full = resolve(dir, entry.name);
    const rel = prefix + "/" + entry.name;

    if (entry.isDirectory()) sources.push(...kotlinSources(full, rel));
    else if (entry.name.endsWith(".kt"))
      sources.push({ file: rel, source: readFileSync(full, "utf8") });
  }

  return sources;
}

function shownSource(commit: string, file: string): SourceFile {
  return { file, source: execFileSync("git", ["show", commit + ":" + file], { encoding: "utf8" }) };
}

/**
 * ea0b4266 put `!!` in the watch sync tests.
 * 654980ae put it in the share bitmap.
 */
export function kotlinBangHistory(): readonly SourceFile[] {
  return [
    shownSource(
      "ea0b4266b958a7ed4fe1b47b4c63db2caf636182",
      "android/app/src/test/kotlin/dev/stammkneipe/makarra/wear/PhoneWatchLinkTest.kt",
    ),
    shownSource(
      "654980ae75db9df66f925b2039337a35436a5a8b",
      "android/app/src/main/kotlin/dev/stammkneipe/makarra/ui/share/ShareBitmap.kt",
    ),
  ];
}
