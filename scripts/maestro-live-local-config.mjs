// Derives the local-only Wrangler config for the live Maestro harness from wrangler.jsonc.
// Strips custom-domain routes (wrangler dev answers 301 on them) and pins paths absolutely so the
// generated file can live under the run's artifacts. Fails closed on any remote target.
import { readFileSync, writeFileSync } from "node:fs";
import { resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { assertLocalWrangler } from "./maestro-live-guard.mjs";

const repoRoot = resolve(fileURLToPath(new URL("..", import.meta.url)));
const args = process.argv.slice(2);
const valueOf = (name) => {
  const index = args.indexOf(name);
  return index === -1 ? undefined : args[index + 1];
};
const configPath = resolve(valueOf("--config") ?? resolve(repoRoot, "wrangler.jsonc"));
const outPath = valueOf("--out");
if (outPath === undefined) {
  console.error("usage: node scripts/maestro-live-local-config.mjs --out <path> [--config <path>]");
  process.exit(2);
}

assertLocalWrangler(configPath, ["dev", "--local"]);

let config = readFileSync(configPath, "utf8");
config = config.replace(/\n\s*"routes"\s*:\s*\[[\s\S]*?\n\s*\],/u, "");
config = config.replace(
  /"main"\s*:\s*"([^"]+)"/u,
  (_, main) => `"main": "${resolve(repoRoot, main)}"`,
);
config = config.replace(
  /"directory"\s*:\s*"\.\/public"/u,
  `"directory": "${resolve(repoRoot, "public")}"`,
);
config = config.replace(
  /"migrations_dir"\s*:\s*"migrations"/u,
  `"migrations_dir": "${resolve(repoRoot, "migrations")}"`,
);
const resolvedOut = resolve(outPath);
writeFileSync(resolvedOut, config, { mode: 0o600 });
assertLocalWrangler(resolvedOut, ["dev", "--local"]);
