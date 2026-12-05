// data/exercises.es.json (ADR-019): one entry per catalog exercise, like data/exercises.de.json,
// with name_es and one instructions_es step per English step. "" means not translated yet.
import { execFileSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";

export const ES_FILE = new URL("../../data/exercises.es.json", import.meta.url);

export function readSpanish() {
  return JSON.parse(readFileSync(ES_FILE, "utf8"));
}

/** Writes the file and formats it with the repo's oxfmt, so mise run check stays green. */
export function writeSpanish(entries) {
  writeFileSync(ES_FILE, JSON.stringify(entries, null, 2) + "\n");
  execFileSync("pnpm", ["exec", "oxfmt", ES_FILE.pathname], { stdio: "ignore" });
}

/** A translated name, and the steps only when every one of them is filled. */
export function translationOf(entry, englishSteps) {
  const name = entry.name_es.trim();

  if (name === "") return undefined;

  const steps = entry.instructions_es.map((step) => step.trim());
  const complete = steps.length === englishSteps.length && steps.every((step) => step !== "");

  return { id: entry.id, name, instructions: complete ? steps : [] };
}
