import { collectFiles, relative } from "./files.ts";
import { type CompilerOptionsFile, type TsConfigFile, equals, readTsConfigFile } from "./json.ts";

export const expectedBaseCompilerOptions = {
  target: "ES2023",
  module: "NodeNext",
  moduleResolution: "NodeNext",
  strict: true,
  noUncheckedIndexedAccess: true,
  exactOptionalPropertyTypes: true,
  noImplicitOverride: true,
  noImplicitReturns: true,
  noFallthroughCasesInSwitch: true,
  noPropertyAccessFromIndexSignature: true,
  noUnusedLocals: true,
  noUnusedParameters: true,
  allowUnreachableCode: false,
  allowUnusedLabels: false,
  useUnknownInCatchVariables: true,
  verbatimModuleSyntax: true,
  isolatedModules: true,
  forceConsistentCasingInFileNames: true,
  skipLibCheck: false,
  composite: true,
  declaration: true,
  sourceMap: true,
};

const allowedOverrideKeys = new Set([
  "lib",
  "types",
  "module",
  "moduleResolution",
  "rootDir",
  "outDir",
  "noEmit",
  "allowImportingTsExtensions",
  "emitDeclarationOnly",
]);

const allowedTopLevelKeys = new Set([
  "extends",
  "compilerOptions",
  "include",
  "exclude",
  "files",
  "references",
]);

function allowedKeyFindings(relativePath: string, compilerOptions: CompilerOptionsFile): string[] {
  const findings: string[] = [];

  for (const key of Object.keys(compilerOptions)) {
    if (!allowedOverrideKeys.has(key)) {
      findings.push(`${relativePath}: compiler option '${key}' is not an allowed override`);
    }
  }

  return findings;
}

function compilerOptionFindings(relativePath: string, config: TsConfigFile): readonly string[] {
  const compilerOptions = config.compilerOptions ?? {};
  const findings = allowedKeyFindings(relativePath, compilerOptions);

  if (relativePath === "tsconfig.json") {
    if (
      compilerOptions["module"] !== "ESNext" ||
      compilerOptions["moduleResolution"] !== "Bundler"
    ) {
      findings.push(
        `${relativePath}: the Worker project must use module ESNext and moduleResolution Bundler`,
      );
    }

    if (compilerOptions["outDir"] !== "dist") {
      findings.push(`${relativePath}: emit declarations to dist; Wrangler bundles src`);
    }
  }

  return findings;
}

export function checkTypeScriptConfigs(root: string): readonly string[] {
  const findings: string[] = [];
  const configs = collectFiles(root).filter((file) => /tsconfig.*\.json$/u.test(file));

  for (const file of configs) {
    const relativePath = relative(root, file);

    let config: TsConfigFile;

    try {
      config = readTsConfigFile(file);
    } catch (error) {
      const reason = error instanceof Error ? error.message : String(error);
      findings.push(`${relativePath}: invalid JSON (${reason})`);
      continue;
    }

    if (relativePath === "tsconfig.base.json") {
      if (!equals(config.compilerOptions, expectedBaseCompilerOptions)) {
        findings.push(`${relativePath}: base compilerOptions deviate from docs/09-tooling.md`);
      }

      continue;
    }

    if (config.extends !== "./tsconfig.base.json" && config.extends !== "../tsconfig.base.json") {
      findings.push(`${relativePath}: every project config must extend tsconfig.base.json`);
      continue;
    }

    for (const key of Object.keys(config)) {
      if (!allowedTopLevelKeys.has(key)) {
        findings.push(`${relativePath}: top-level key '${key}' is not allowed`);
      }
    }

    findings.push(...compilerOptionFindings(relativePath, config));
  }

  return findings;
}
