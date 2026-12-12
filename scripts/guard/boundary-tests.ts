import assert from "node:assert/strict";
import { spawnSync } from "node:child_process";
import { createRequire } from "node:module";
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import test from "node:test";

interface ForbiddenRule {
  readonly name: string;
}

interface CruiseFile {
  readonly forbidden: readonly ForbiddenRule[];
}

const require = createRequire(join(process.cwd(), "package.json"));

function cruiseFile(): CruiseFile {
  // SAFETY: .dependency-cruiser.cjs is the module this test loads; only `forbidden` is read.
  return require(join(process.cwd(), ".dependency-cruiser.cjs")) as CruiseFile;
}

function writeFixture(directory: string): void {
  const rule = cruiseFile().forbidden.filter((item) => item.name === "mcp-not-routes");

  assert.equal(rule.length, 1);

  mkdirSync(join(directory, "src", "mcp"), { recursive: true });
  mkdirSync(join(directory, "src", "routes"), { recursive: true });
  writeFileSync(
    join(directory, "tsconfig.json"),
    JSON.stringify({
      compilerOptions: {
        target: "ES2023",
        module: "ESNext",
        moduleResolution: "bundler",
        strict: true,
        noEmit: true,
      },
      include: ["src"],
    }),
  );
  writeFileSync(
    join(directory, ".dependency-cruiser.cjs"),
    "module.exports = " +
      JSON.stringify({
        options: {
          doNotFollow: { path: "node_modules" },
          tsPreCompilationDeps: true,
          tsConfig: { fileName: "tsconfig.json" },
        },
        forbidden: rule,
      }) +
      ";\n",
  );
  // shrunk: the import line from c9a7ddb^:src/mcp/plan-tools.ts (PR #181).
  writeFileSync(
    join(directory, "src", "mcp", "bad.ts"),
    'import { preparePlan } from "../routes/plans";\n',
  );
  writeFileSync(
    join(directory, "src", "routes", "plans.ts"),
    "export function preparePlan(): void {}\n",
  );
}

await test("shrunk: mcp-not-routes flags the route import from c9a7ddb^", () => {
  const directory = mkdtempSync(join(tmpdir(), "makarra-mcp-boundary-"));

  try {
    writeFixture(directory);

    const result = spawnSync(
      join(process.cwd(), "node_modules", ".bin", "depcruise"),
      ["src", "--config", ".dependency-cruiser.cjs", "--output-type", "err-long"],
      { cwd: directory, encoding: "utf8" },
    );
    const output = (result.stdout ?? "") + (result.stderr ?? "");

    assert.equal(result.status, 1, output);
    assert.match(output, /error mcp-not-routes: src\/mcp\/bad\.ts → src\/routes\/plans\.ts/);
    assert.match(output, /Move the shared function to src\/services/);
  } finally {
    rmSync(directory, { recursive: true, force: true });
  }
});
