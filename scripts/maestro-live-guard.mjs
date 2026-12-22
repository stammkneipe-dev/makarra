// Fail-closed guard for every Wrangler call of the live Maestro harness. Refuses remote targets.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { pathToFileURL } from "node:url";

const REMOTE_FLAG = /^(?:--remote|-r)$/u;
const REMOTE_CONFIG = /\bremote["']?\s*:\s*true\b/u;

export function assertLocalWrangler(configPath, args) {
  const config = readFileSync(configPath, "utf8");
  if (REMOTE_CONFIG.test(config)) {
    throw new Error(`wrangler config ${configPath} enables a remote binding (remote: true)`);
  }
  for (const arg of args) {
    if (REMOTE_FLAG.test(arg) || arg.startsWith("--remote=")) {
      throw new Error(`wrangler argument targets remote resources: ${arg}`);
    }
    if (arg === "--tunnel" || arg.startsWith("--tunnel=")) {
      throw new Error(`wrangler argument exposes the local Worker: ${arg}`);
    }
  }
  const command = args[0];
  if ((command === "dev" || command === "d1") && !args.includes("--local")) {
    throw new Error(`wrangler ${command} must pass --local in the live Maestro harness`);
  }
}

function parseCli(argv) {
  const separator = argv.indexOf("--");
  const head = separator === -1 ? argv : argv.slice(0, separator);
  const tail = separator === -1 ? [] : argv.slice(separator + 1);
  let config = "wrangler.jsonc";
  for (let i = 0; i < head.length; i += 1) {
    if (head[i] === "--config" && head[i + 1] !== undefined) {
      config = head[i + 1];
      i += 1;
    } else {
      throw new Error(`unknown guard argument: ${head[i]}`);
    }
  }
  return { config: resolve(config), args: tail };
}

if (process.argv[1] !== undefined && import.meta.url === pathToFileURL(process.argv[1]).href) {
  try {
    const { config, args } = parseCli(process.argv.slice(2));
    assertLocalWrangler(config, args);
  } catch (error) {
    console.error(`maestro-live guard: ${error.message}`);
    process.exit(1);
  }
}
