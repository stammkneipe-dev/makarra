// Writes the catalog exercises without a Spanish name into translation work files (ADR-019).
//
//   node scripts/i18n-export-exercises.mjs <out-dir>
//
// Each ex-<n>.json holds at most 100 entries:
//   { "id", "en_name", "en_instructions", "de_name", "es_name", "es_instructions" }
// es_instructions has one "" per English step. Fill es_name and every step, then run
// scripts/i18n-import-exercises.mjs on the same directory. English and German come from the
// migrations, rehearsed in memory, so the file matches what D1 holds.
import { mkdirSync, writeFileSync } from "node:fs";
import { join } from "node:path";

import { catalogRows, migratedCatalog } from "./i18n/catalog-db.mjs";
import { readSpanish } from "./i18n/exercises-es.mjs";

const CHUNK = 100;
const out = process.argv[2];

if (out === undefined) {
  console.error("usage: node scripts/i18n-export-exercises.mjs <out-dir>");
  process.exit(2);
}

const spanish = new Map(readSpanish().map((entry) => [entry.id, entry]));
const { db } = migratedCatalog();
const items = catalogRows(db)
  .filter((row) => (spanish.get(row.id)?.name_es ?? "").trim() === "")
  .map((row) => ({
    id: row.id,
    en_name: row.name,
    en_instructions: row.instructions,
    de_name: row.name_de,
    es_name: "",
    es_instructions: row.instructions.map(() => ""),
  }));

mkdirSync(out, { recursive: true });

const files = [];

for (let start = 0; start < items.length; start += CHUNK) {
  const name = `ex-${String(files.length + 1).padStart(2, "0")}.json`;

  writeFileSync(join(out, name), JSON.stringify(items.slice(start, start + CHUNK), null, 2) + "\n");
  files.push(name);
}

console.log(`${items.length} exercises in ${files.length} files`);
