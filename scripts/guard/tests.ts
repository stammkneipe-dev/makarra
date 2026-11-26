import assert from "node:assert/strict";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";

import { scanEscapeHatches } from "./main.ts";

function withTempDir(run: (root: string) => void): void {
  const directory = mkdtempSync(join(tmpdir(), "fitness-tracker-guard-"));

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
