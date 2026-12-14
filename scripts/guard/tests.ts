import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";

import { pluginPromptFindings } from "../plugin-prompts.ts";
import { conflictMarkerLines, scanConflictMarkers, scanEscapeHatches } from "./main.ts";

await import("./boundary-tests.ts");

await test("plugin prompts match scripts/plugin-prompts.ts", () => {
  assert.deepEqual(pluginPromptFindings(process.cwd()), []);
});

const markerWidth = 7;
const opening = "<".repeat(markerWidth) + " HEAD";
const split = "=".repeat(markerWidth);
const closing = ">".repeat(markerWidth) + " other";

function withTempDir(run: (root: string) => void): void {
  const directory = mkdtempSync(join(tmpdir(), "makarra-guard-"));

  try {
    run(directory);
  } finally {
    rmSync(directory, { recursive: true, force: true });
  }
}

await test("scanEscapeHatches rejects every documented escape hatch", () => {
  withTempDir((root) => {
    writeFileSync(
      join(root, "bad.ts"),
      [
        "// @ts-ignore",
        "const value = input as any;",
        "const second = input as unknown as string;",
        "const third = record!.field;",
        "// oxlint-disable-next-line",
        "// @ts-expect-error",
        "export const values = 1;",
        "",
      ].join("\n"),
    );

    const findings = scanEscapeHatches(root);
    assert.equal(findings.length, 6);
    assert.ok(findings.some((finding) => finding.message.includes("as any")));
    assert.ok(findings.some((finding) => finding.message.includes("as unknown as")));
    assert.ok(findings.some((finding) => finding.message.includes("non-null")));
    assert.ok(findings.some((finding) => finding.message.includes("oxlint-disable")));
    assert.ok(findings.some((finding) => finding.message.includes("@ts-expect-error")));
  });
});

function git(directory: string, args: readonly string[]): void {
  execFileSync("git", ["-c", "core.hooksPath=/dev/null", ...args], {
    cwd: directory,
    stdio: "ignore",
  });
}

await test("scanConflictMarkers reports a tracked conflict and ignores a setext heading", () => {
  withTempDir((root) => {
    git(root, ["init", "-q"]);
    writeFileSync(join(root, "bad.ts"), [opening, "kept", split, "other", closing, ""].join("\n"));
    writeFileSync(join(root, "heading.md"), ["Title", split, "", "body", ""].join("\n"));
    git(root, ["add", "bad.ts", "heading.md"]);

    const findings = scanConflictMarkers(root);

    assert.deepEqual(
      findings.map((finding) => finding.file + ":" + String(finding.line)),
      ["bad.ts:1", "bad.ts:3", "bad.ts:5"],
    );
    assert.ok(findings.every((finding) => finding.message.includes("keep one side")));
  });
});

await test("shrunk: conflict markers committed in 3408e22 (PR #117)", () => {
  const text = execFileSync(
    "git",
    ["show", "3408e2201cef5dc60079d797bd5ed1a1677c47b0:vitest.config.ts"],
    { encoding: "utf8" },
  );
  const lines = conflictMarkerLines(text);

  assert.deepEqual(lines, [182, 183, 186]);
});
