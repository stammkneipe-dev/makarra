import { readFileSync } from "node:fs";
import { join } from "node:path";

import { escapeRegExp, readPackageJsonFile } from "./json.ts";

function registerPattern(name: string): string {
  return `(^|[^A-Za-z0-9_-])${escapeRegExp(name)}([^A-Za-z0-9_-]|$)`;
}

export function checkDependencyRegister(root: string): readonly string[] {
  const findings: string[] = [];
  const register = readFileSync(join(root, "docs", "dependencies.md"), "utf8");
  const pkg = readPackageJsonFile(join(root, "package.json"));

  for (const group of ["dependencies", "devDependencies"] as const) {
    for (const name of Object.keys(pkg[group] ?? {})) {
      const pattern = new RegExp(registerPattern(name), "u");

      if (!pattern.test(register)) {
        findings.push(`package.json: dependency '${name}' is missing from docs/dependencies.md`);
      }
    }
  }

  return findings;
}
