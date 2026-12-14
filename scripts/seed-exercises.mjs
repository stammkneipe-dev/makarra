// Writes migrations/0002_catalog.sql and migrations/0005_catalog_details.sql from the pinned
// free-exercise-db snapshot (PLAN.md "Seed data") and the German texts in data/exercises.de.json.
// It also writes migrations/0013_catalog_muscles.sql through SOURCE_MUSCLES in src/domain/muscles.ts.
// Run once at authoring time:
// node --experimental-strip-types --import ./scripts/ts-resolve.mjs scripts/seed-exercises.mjs
// Tests and the Worker never fetch it.
import { readFileSync, writeFileSync } from "node:fs";

import { countsAsSecondary, MUSCLES, muscleOfSource } from "../src/domain/muscles.ts";

const SNAPSHOT =
  "https://raw.githubusercontent.com/stammkneipe-dev/free-exercise-db/" +
  "fe40028def68793fbd5c652402420a4c63d28a1e/dist/exercises.json";

const CREATED_AT = "2026-12-01T00:00:00.000Z";

const MUSCLE_GROUP = {
  chest: "chest",
  lats: "back",
  "middle back": "back",
  "lower back": "back",
  traps: "back",
  shoulders: "shoulders",
  neck: "shoulders",
  biceps: "arms",
  triceps: "arms",
  forearms: "arms",
  abdominals: "core",
  abductors: "legs",
  adductors: "legs",
  quadriceps: "legs",
  hamstrings: "legs",
  calves: "legs",
  glutes: "legs",
};

const STRENGTH = new Set([
  "strength",
  "powerlifting",
  "olympic weightlifting",
  "strongman",
  "plyometrics",
]);

const ERGOMETER = {
  id: "ergometer",
  name: "Indoor-Bike (Zwift)",
  muscle_group: "cardio",
  kind: "bike",
  video_url: null,
  instructions: [],
  image_count: 0,
  muscles: [],
};

const GERMAN = new Map(
  JSON.parse(readFileSync(new URL("../data/exercises.de.json", import.meta.url), "utf8")).map(
    (entry) => [entry.id, entry],
  ),
);

GERMAN.set("ergometer", { id: "ergometer", name_de: "Indoor-Bike (Zwift)", instructions_de: [] });

function slug(id) {
  return id
    .toLowerCase()
    .replaceAll(/[^a-z0-9]+/gu, "-")
    .replaceAll(/^-|-$/gu, "");
}

function sqlText(value) {
  return value === null ? "NULL" : "'" + value.replaceAll("'", "''") + "'";
}

const OVERRIDES = JSON.parse(
  readFileSync(new URL("../data/exercise-muscles.overrides.json", import.meta.url), "utf8"),
);

function mapped(source, id) {
  const muscle = muscleOfSource(source);

  if (muscle === undefined) throw new Error("unmapped muscle " + source + " on " + id);

  return muscle;
}

// One entry per muscle, primary wins, in taxonomy order, so the JSON is stable.
function musclesOf(exercise) {
  const id = slug(exercise.id);
  const override = OVERRIDES[id];
  const sourcePrimary = (exercise.primaryMuscles ?? []).map((source) => mapped(source, id));
  const primary = new Set(override?.primary ?? sourcePrimary);
  // An overridden primary muscle still works, so it stays as a secondary one.
  const secondary = new Set(
    [
      ...sourcePrimary,
      ...(exercise.secondaryMuscles ?? [])
        .filter(countsAsSecondary)
        .map((source) => mapped(source, id)),
    ].filter((muscle) => !primary.has(muscle)),
  );

  return MUSCLES.flatMap((muscle) =>
    primary.has(muscle)
      ? [{ muscle, role: "primary" }]
      : secondary.has(muscle)
        ? [{ muscle, role: "secondary" }]
        : [],
  );
}

function toRow(exercise) {
  const primary = exercise.primaryMuscles?.[0];
  const group = MUSCLE_GROUP[primary];

  if (group === undefined) throw new Error("unmapped muscle " + primary + " on " + exercise.id);

  const url = exercise.videoUrl;

  return {
    id: slug(exercise.id),
    name: exercise.name,
    muscle_group: group,
    kind: "strength",
    video_url: typeof url === "string" && url.startsWith("https://") ? url : null,
    instructions: exercise.instructions ?? [],
    image_count: exercise.images?.length ?? 0,
    muscles: musclesOf(exercise),
  };
}

const response = await fetch(SNAPSHOT);

if (!response.ok) throw new Error("snapshot fetch failed: " + response.status);

const exercises = await response.json();
const rows = exercises.filter((exercise) => STRENGTH.has(exercise.category)).map(toRow);

rows.push(ERGOMETER);
rows.sort((left, right) => (left.id < right.id ? -1 : left.id > right.id ? 1 : 0));

const ids = new Set(rows.map((row) => row.id));

if (ids.size !== rows.length) throw new Error("duplicate slug in the catalog");

// D1 rejects one statement for the whole catalog (SQLITE_TOOBIG), so the rows go in batches.
const BATCH = 100;

function insertBatch(batch) {
  const values = batch.map(
    (row) =>
      "  (" +
      [row.id, row.name, row.muscle_group, row.kind, row.video_url, CREATED_AT]
        .map(sqlText)
        .join(", ") +
      ")",
  );

  return (
    "INSERT INTO exercises (id, name, muscle_group, kind, video_url, created_at) VALUES\n" +
    values.join(",\n") +
    "\nON CONFLICT (id) DO UPDATE SET\n" +
    "  name = excluded.name,\n" +
    "  muscle_group = excluded.muscle_group,\n" +
    "  kind = excluded.kind,\n" +
    "  video_url = excluded.video_url\n" +
    "WHERE exercises.user_id IS NULL;\n"
  );
}

const statements = [];

for (let start = 0; start < rows.length; start += BATCH) {
  statements.push(insertBatch(rows.slice(start, start + BATCH)));
}

const sql =
  "-- Generated by scripts/seed-exercises.mjs from free-exercise-db @ fe40028d. Do not edit.\n" +
  statements.join("\n");

writeFileSync(new URL("../migrations/0002_catalog.sql", import.meta.url), sql);

function detailsUpdate(row) {
  const german = GERMAN.get(row.id);

  if (german === undefined) throw new Error("no German text for " + row.id);

  if (german.instructions_de.length !== row.instructions.length)
    throw new Error("step count differs for " + row.id);

  return (
    "UPDATE exercises SET " +
    "name_de = " +
    sqlText(german.name_de) +
    ", " +
    "instructions = " +
    sqlText(JSON.stringify(row.instructions)) +
    ", " +
    "instructions_de = " +
    sqlText(JSON.stringify(german.instructions_de)) +
    ", " +
    "image_count = " +
    row.image_count +
    " WHERE id = " +
    sqlText(row.id) +
    " AND user_id IS NULL;"
  );
}

const details =
  "-- Generated by scripts/seed-exercises.mjs from free-exercise-db @ fe40028d and\n" +
  "-- data/exercises.de.json. Do not edit. Re-running it changes nothing.\n" +
  rows.map(detailsUpdate).join("\n") +
  "\n";

writeFileSync(new URL("../migrations/0005_catalog_details.sql", import.meta.url), details);
console.warn("wrote " + rows.length + " catalog rows with details");

for (const id of Object.keys(OVERRIDES)) {
  if (!ids.has(id)) throw new Error("override for unknown exercise " + id);
}

const muscles =
  "-- Generated by scripts/seed-exercises.mjs from free-exercise-db @ fe40028d,\n" +
  "-- src/domain/muscles.ts and data/exercise-muscles.overrides.json. Do not edit.\n" +
  rows
    .filter((row) => row.muscles.length > 0)
    .map(
      (row) =>
        "UPDATE exercises SET muscles = " +
        sqlText(JSON.stringify(row.muscles)) +
        " WHERE id = " +
        sqlText(row.id) +
        " AND user_id IS NULL;",
    )
    .join("\n") +
  "\n";

writeFileSync(new URL("../migrations/0013_catalog_muscles.sql", import.meta.url), muscles);
