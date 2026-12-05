// Writes the iOS keys that still lack en or es into translation work files (issue #52) and
// refreshes ios/i18n-pending.json, the allowlist the coverage test in MakarraTests reads.
//
//   node scripts/i18n-export.mjs <out-dir>
//
// Each work file ios-<n>.json holds at most 150 entries:
//   { "catalog", "key", "comment", "de", "en", "es" }
// "de" is a string, { "one", "other" } for a plural, or a list of Siri phrases; "en" and "es" have
// the same shape and are empty. Fill them, then run scripts/i18n-import.mjs on the same directory.
// With a build in ios/build/DerivedData the comment names the Swift files that use the key.
import { mkdirSync, readdirSync, readFileSync, existsSync, writeFileSync } from "node:fs";
import { basename, join } from "node:path";

import { CHUNK, PENDING, emptyLike, pendingKeys, sourceText } from "./i18n/work-files.mjs";
import { CATALOGS, LANGUAGES, readCatalog } from "./i18n/xcstrings.mjs";

const IOS = new URL("../ios/", import.meta.url).pathname;
const out = process.argv[2];

if (out === undefined) {
  console.error("usage: node scripts/i18n-export.mjs <out-dir>");
  process.exit(2);
}

function stringsdataFiles(dir) {
  if (!existsSync(dir)) return [];

  return readdirSync(dir, { recursive: true, encoding: "utf8" })
    .filter((path) => path.endsWith(".stringsdata") && path.includes("/arm64/"))
    .filter((path) => !path.includes("Tests.build"))
    .map((path) => join(dir, path));
}

/** key → Swift file names, from the compiler's .stringsdata (JSON since Xcode 26). */
function usages() {
  const found = new Map();

  for (const file of stringsdataFiles(join(IOS, "build/DerivedData/Build/Intermediates.noindex"))) {
    let data;

    try {
      data = JSON.parse(readFileSync(file, "utf8"));
    } catch {
      continue;
    }

    const source = typeof data.source === "string" ? basename(data.source) : undefined;

    for (const entries of Object.values(data.tables ?? {}))
      for (const entry of entries) {
        if (source === undefined) continue;

        const files = found.get(entry.key) ?? new Set();

        files.add(source);
        found.set(entry.key, files);
      }
  }

  return found;
}

function comment(catalog, key, entry, used) {
  const parts = [];

  if (typeof entry.comment === "string" && entry.comment !== "") parts.push(entry.comment);

  if (catalog.endsWith("InfoPlist.xcstrings"))
    parts.push(`iOS permission prompt (${key}); full sentence, shown in a system alert`);

  if (catalog.endsWith("AppShortcuts.xcstrings"))
    parts.push("Siri / Shortcuts phrases; a list, every phrase must contain ${applicationName}");

  if (entry.localizations?.de?.variations?.plural !== undefined)
    parts.push('plural: fill "one" and "other"');

  const files = used.get(key);

  if (files !== undefined) parts.push("used in " + [...files].sort().join(", "));

  return parts.join("; ");
}

const used = usages();
const items = [];
const pending = {};

for (const catalog of CATALOGS) {
  const data = readCatalog(join(IOS, catalog));
  const keys = pendingKeys(data);

  pending[catalog] = keys;

  for (const key of keys) {
    const entry = data.strings[key] ?? {};
    const de = sourceText(key, entry);
    const item = { catalog, key, comment: comment(catalog, key, entry, used), de };

    for (const language of LANGUAGES) item[language] = emptyLike(de);

    items.push(item);
  }
}

mkdirSync(out, { recursive: true });

const files = [];

for (let start = 0; start < items.length; start += CHUNK) {
  const name = `ios-${String(files.length + 1).padStart(2, "0")}.json`;

  writeFileSync(join(out, name), JSON.stringify(items.slice(start, start + CHUNK), null, 2) + "\n");
  files.push(name);
}

writeFileSync(join(IOS, PENDING), JSON.stringify(pending, null, 2) + "\n");
console.log(`${items.length} keys in ${files.length} files: ${files.join(", ")}`);
