// Merges filled exercise work files (ex-<n>.json from scripts/i18n-export-exercises.mjs) into
// data/exercises.es.json (ADR-019). Then scripts/seed-exercise-translations.mjs writes the migration.
//
//   node scripts/i18n-import-exercises.mjs <dir>
//
// An entry with an empty es_name is skipped. Steps count only when there is one per English step;
// a work file with another step count fails the run before anything is written.
import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";

import { readSpanish, writeSpanish } from "./i18n/exercises-es.mjs";

const dir = process.argv[2];

if (dir === undefined) {
  console.error("usage: node scripts/i18n-import-exercises.mjs <dir>");
  process.exit(2);
}

const entries = readSpanish();
const byId = new Map(entries.map((entry) => [entry.id, entry]));
const files = readdirSync(dir)
  .filter((name) => /^ex-\d+\.json$/u.test(name))
  .sort();
const problems = [];
let merged = 0;

for (const name of files) {
  for (const item of JSON.parse(readFileSync(join(dir, name), "utf8"))) {
    const entry = byId.get(item.id);

    if (entry === undefined) {
      problems.push(`${name}: data/exercises.es.json has no exercise ${item.id}`);
      continue;
    }

    if (typeof item.es_name !== "string" || item.es_name.trim() === "") continue;

    const steps = Array.isArray(item.es_instructions) ? item.es_instructions : [];

    if (steps.length !== entry.instructions_es.length || steps.some((s) => typeof s !== "string")) {
      problems.push(
        `${name}: ${item.id} has ${steps.length} steps, English has ${entry.instructions_es.length}`,
      );
      continue;
    }

    entry.name_es = item.es_name.trim();
    entry.instructions_es = steps.map((step) => step.trim());
    merged += 1;
  }
}

if (problems.length > 0) {
  console.error(problems.join("\n"));
  console.error(`i18n-import-exercises: ${problems.length} problems, nothing written`);
  process.exit(1);
}

writeSpanish(entries);

const left = entries.filter((entry) => entry.name_es === "").length;

console.log(`i18n-import-exercises: ${merged} exercises from ${files.length} files, ${left} left`);
