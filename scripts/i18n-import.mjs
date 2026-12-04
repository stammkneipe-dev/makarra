// Merges filled translation work files (ios-<n>.json from scripts/i18n-export.mjs) back into the
// iOS String Catalogs with state "translated", then rewrites ios/i18n-pending.json with what is
// still missing. Once every key has en and es the allowlist is empty and the coverage test in
// MakarraTests guards every new key (issue #52).
//
//   node scripts/i18n-import.mjs <dir>
//
// An entry with an empty en or es is skipped for that language. An entry whose placeholders differ
// from the German source fails the whole run before anything is written.
import { readdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";

import { PENDING, localization, pendingKeys, problem } from "./i18n/work-files.mjs";
import { CATALOGS, LANGUAGES, readCatalog, writeCatalog } from "./i18n/xcstrings.mjs";

const IOS = new URL("../ios/", import.meta.url).pathname;
const dir = process.argv[2];

if (dir === undefined) {
  console.error("usage: node scripts/i18n-import.mjs <dir>");
  process.exit(2);
}

const files = readdirSync(dir)
  .filter((name) => /^ios-\d+\.json$/u.test(name))
  .sort();
const catalogs = new Map(CATALOGS.map((path) => [path, readCatalog(join(IOS, path))]));
const problems = [];
let merged = 0;

for (const name of files) {
  const items = JSON.parse(readFileSync(join(dir, name), "utf8"));

  for (const item of items) {
    const catalog = catalogs.get(item.catalog);
    const entry = catalog?.strings[item.key];

    if (entry === undefined) {
      problems.push(`${name}: ${item.catalog} has no key ${JSON.stringify(item.key)}`);
      continue;
    }

    for (const language of LANGUAGES) {
      const found = problem(item, language);

      if (found !== undefined) {
        problems.push(`${name}: ${JSON.stringify(item.key)} ${language}: ${found}`);
        continue;
      }

      const value = item[language];
      const empty =
        value === "" || (Array.isArray(value) && value.length === 0) || value === undefined;

      if (empty || Object.values(value).some((v) => v === "")) continue;

      entry.localizations = { ...entry.localizations, [language]: localization(value) };
      merged += 1;
    }
  }
}

if (problems.length > 0) {
  console.error(problems.join("\n"));
  console.error(`i18n-import: ${problems.length} problems, nothing written`);
  process.exit(1);
}

const pending = {};

for (const [path, catalog] of catalogs) {
  writeCatalog(join(IOS, path), catalog);
  pending[path] = pendingKeys(catalog);
}

writeFileSync(join(IOS, PENDING), JSON.stringify(pending, null, 2) + "\n");

const left = Object.values(pending).reduce((sum, keys) => sum + keys.length, 0);

console.log(`i18n-import: ${merged} translations from ${files.length} files, ${left} keys pending`);
