import { execFileSync } from "node:child_process";
import { readFileSync } from "node:fs";
import { join } from "node:path";

const markerWidth = 7;

const oursMarker = "<".repeat(markerWidth) + " ";
const theirsMarker = ">".repeat(markerWidth) + " ";
const baseMarker = "|".repeat(markerWidth) + " ";
const splitMarker = "=".repeat(markerWidth);

export const conflictMarkerMessage =
  "unresolved git conflict marker; delete the marker lines and keep one side";

const binaryExtensions = new Set([
  "png",
  "webp",
  "jpg",
  "jpeg",
  "gif",
  "ico",
  "jar",
  "pdf",
  "woff",
  "woff2",
  "ttf",
  "otf",
  "mp4",
  "zip",
]);

interface ConflictFinding {
  readonly file: string;
  readonly line: number;
  readonly message: string;
}

function extensionOf(path: string): string {
  const slash = path.lastIndexOf("/");
  const name = slash === -1 ? path : path.slice(slash + 1);
  const dot = name.lastIndexOf(".");

  return dot === -1 ? "" : name.slice(dot + 1).toLowerCase();
}

/**
 * Line numbers of git conflict markers. A line of only seven `=` counts when the file also has an
 * opening marker, so a Markdown setext heading of that length does not.
 */
export function conflictMarkerLines(text: string): readonly number[] {
  const lines = text.split(/\r?\n/u);
  let opened = false;

  for (const line of lines) {
    if (line.startsWith(oursMarker)) opened = true;
  }

  const hits: number[] = [];

  for (const [index, line] of lines.entries()) {
    const edge =
      line.startsWith(oursMarker) || line.startsWith(theirsMarker) || line.startsWith(baseMarker);
    const split = opened && line === splitMarker;

    if (edge || split) hits.push(index + 1);
  }

  return hits;
}

function trackedPaths(root: string): readonly string[] {
  const output = execFileSync("git", ["ls-files", "-z"], { cwd: root, encoding: "utf8" });
  const paths: string[] = [];

  for (const path of output.split("\0")) {
    if (path.length > 0) paths.push(path);
  }

  return paths;
}

export function scanConflictMarkers(root: string): readonly ConflictFinding[] {
  const findings: ConflictFinding[] = [];

  for (const path of trackedPaths(root)) {
    if (binaryExtensions.has(extensionOf(path))) continue;

    const bytes = readFileSync(join(root, path));

    if (bytes.includes(0)) continue;

    for (const line of conflictMarkerLines(bytes.toString("utf8"))) {
      findings.push({ file: path, line, message: conflictMarkerMessage });
    }
  }

  return findings;
}
