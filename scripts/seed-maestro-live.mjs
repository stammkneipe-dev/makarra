// Seeds the deterministic user, API token and baseline plan into local D1 only.
// Usage: node scripts/seed-maestro-live.mjs --persist-to <dir> [--sql-file <path>]
import { spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import {
  berlinToday,
  LIVE_INTRO_ACCOUNTS,
  LIVE_TOKEN,
  seedIntroSql,
  seedSql,
} from "./maestro-live-fixture.mjs";
import { assertLocalWrangler } from "./maestro-live-guard.mjs";

const repoRoot = resolve(fileURLToPath(new URL("..", import.meta.url)));
const configPath = resolve(repoRoot, "wrangler.jsonc");

function argument(name) {
  const index = process.argv.indexOf(name);
  return index === -1 ? undefined : process.argv[index + 1];
}

const persistTo = argument("--persist-to");
const sqlFile = argument("--sql-file");
if (persistTo === undefined && sqlFile === undefined) {
  console.error("usage: node scripts/seed-maestro-live.mjs --persist-to <dir> [--sql-file <path>]");
  process.exit(2);
}

const tokenHash = createHash("sha256").update(LIVE_TOKEN).digest("hex");
const introTokenHashes = LIVE_INTRO_ACCOUNTS.map((account) =>
  createHash("sha256").update(account.token).digest("hex"),
);
const sql = seedSql(tokenHash, berlinToday()) + seedIntroSql(introTokenHashes);
const scratch = mkdtempSync(join(tmpdir(), "maestro-live-seed-"));
const targetSql = sqlFile === undefined ? join(scratch, "seed.sql") : resolve(sqlFile);

try {
  writeFileSync(targetSql, sql, { mode: 0o600 });
  if (persistTo !== undefined) {
    const args = [
      "d1",
      "execute",
      "makarra",
      "--local",
      "--persist-to",
      resolve(persistTo),
      "--file",
      targetSql,
      "--yes",
    ];
    assertLocalWrangler(configPath, args);
    const result = spawnSync("pnpm", ["exec", "wrangler", ...args], {
      cwd: repoRoot,
      encoding: "utf8",
      stdio: "inherit",
    });
    if (result.status !== 0) process.exit(result.status ?? 1);
  }
} finally {
  if (sqlFile === undefined) rmSync(scratch, { recursive: true, force: true });
}
