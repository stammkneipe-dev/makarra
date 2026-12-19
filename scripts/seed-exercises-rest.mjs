// Writes migrations/0043_catalog_stretching_cardio.sql: the free-exercise-db rows that
// scripts/seed-exercises.mjs skipped (categories stretching and cardio), from the same pinned
// snapshot, plus upstream corrections that are clearly right (yuhonas/free-exercise-db #52, #53,
// #55, #56, #57, #58, #59, #60). German names come from data/exercises-stretching-cardio.de.json;
// German steps are not translated yet, so the apps show the English steps (exercise-locale.ts).
// Run once at authoring time:
//   node --experimental-strip-types --import ./scripts/ts-resolve.mjs scripts/seed-exercises-rest.mjs
import { readFileSync, writeFileSync } from "node:fs";

import { countsAsSecondary, MUSCLES, muscleOfSource } from "../src/domain/muscles.ts";

const PIN = "fe40028def68793fbd5c652402420a4c63d28a1e";
const SNAPSHOT =
  "https://raw.githubusercontent.com/stammkneipe-dev/free-exercise-db/" +
  PIN +
  "/dist/exercises.json";
const CREATED_AT = "2026-12-19T00:00:00.000Z";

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

// Same mapping as migrations/0029_catalog_equipment.sql; foam roll and exercise ball stay NULL.
const EQUIPMENT = {
  "body only": "bodyweight",
  machine: "machine",
  other: "other",
};

// Upstream equipment null, but the steps need nothing beyond the floor (reviewed by hand against
// the instructions: no partner, chair, wall, band, step or support).
const BODYWEIGHT_REVIEWED = new Set([
  "ankle-on-the-knee",
  "arm-circles",
  "cat-stretch",
  "childs-pose",
  "chin-to-chest-stretch",
  "crossover-reverse-lunge",
  "dancers-stretch",
  "dynamic-back-stretch",
  "dynamic-chest-stretch",
  "elbow-circles",
  "elbows-back",
  "frog-hops",
  "groin-and-back-stretch",
  "hug-knees-to-chest",
  "knee-across-the-body",
  "kneeling-forearm-stretch",
  "kneeling-hip-flexor",
  "leg-up-hamstring-stretch",
  "looking-at-ceiling",
  "middle-back-stretch",
  "on-your-side-quad-stretch",
  "one-half-locust",
  "one-knee-to-chest",
  "overhead-stretch",
  "pelvic-tilt-into-bridge",
  "runners-stretch",
  "seated-floor-hamstring-stretch",
  "seated-overhead-stretch",
  "shoulder-circles",
  "shoulder-raise",
  "shoulder-stretch",
  "side-lying-floor-stretch",
  "side-lying-groin-stretch",
  "side-neck-stretch",
  "side-wrist-pull",
  "sit-squats",
  "split-squats",
  "standing-hip-flexors",
  "standing-pelvic-tilt",
  "standing-soleus-and-achilles-stretch",
  "standing-toe-touches",
  "the-straddle",
  "tricep-side-stretch",
  "triceps-stretch",
  "upper-back-leg-grab",
  "upper-back-stretch",
  "upward-stretch",
  "windmills",
  "worlds-greatest-stretch",
]);

// Upstream PRs #53, #55, #59 rename mislabeled rows; #56 and #59 move them to plyometrics.
const RENAMES = {
  "crossover-reverse-lunge": "Reverse Lunge with Torso Rotation",
  "dancers-stretch": "Seated Spinal Twist",
  "split-squats": "Alternating Split Squat Jumps",
};
const PLYOMETRICS = new Set(["frog-hops", "split-squats"]);

const GERMAN = JSON.parse(
  readFileSync(new URL("../data/exercises-stretching-cardio.de.json", import.meta.url), "utf8"),
);

function slug(id) {
  return id
    .toLowerCase()
    .replaceAll(/[^a-z0-9]+/gu, "-")
    .replaceAll(/^-|-$/gu, "");
}

function sqlText(value) {
  return value === null ? "NULL" : "'" + value.replaceAll("'", "''") + "'";
}

function musclesOf(exercise) {
  const primary = new Set(exercise.primaryMuscles.map(muscleOfSource));
  const secondary = new Set(
    exercise.secondaryMuscles
      .filter(countsAsSecondary)
      .map(muscleOfSource)
      .filter((muscle) => !primary.has(muscle)),
  );

  return MUSCLES.flatMap((muscle) =>
    primary.has(muscle)
      ? [{ muscle, role: "primary" }]
      : secondary.has(muscle)
        ? [{ muscle, role: "secondary" }]
        : [],
  );
}

/**
 * Stretches are strength rows so every app logs them: a hold (force static) is measure time, a
 * movement counts reps. Their muscles stay [] so a stretch never counts as a hard set in muscle
 * volume; muscle_group still sorts and filters them. Plyometric corrections get muscles like
 * scripts/seed-exercises.mjs. Cardio rows are kind cardio, muscle_group cardio, like 0008.
 */
function toRow(exercise) {
  const id = slug(exercise.id);
  const german = GERMAN[id];

  if (german === undefined) throw new Error("no German name for " + id);

  const cardio = exercise.category === "cardio";
  const plyo = PLYOMETRICS.has(id);
  const group = cardio ? "cardio" : MUSCLE_GROUP[exercise.primaryMuscles[0]];

  if (group === undefined) throw new Error("unmapped muscle on " + id);

  const equipment = BODYWEIGHT_REVIEWED.has(id)
    ? "bodyweight"
    : (EQUIPMENT[exercise.equipment] ?? null);
  const url = exercise.videoUrl;

  return {
    id,
    name: RENAMES[id] ?? exercise.name,
    name_de: german,
    muscle_group: group,
    kind: cardio ? "cardio" : "strength",
    measure: !cardio && !plyo && exercise.force === "static" ? "time" : "reps",
    equipment,
    video_url: typeof url === "string" && url.startsWith("https://") ? url : null,
    instructions: exercise.instructions,
    image_count: exercise.images.length,
    muscles: plyo ? musclesOf(exercise) : [],
  };
}

const response = await fetch(SNAPSHOT);

if (!response.ok) throw new Error("snapshot fetch failed: " + response.status);

const all = await response.json();
const rows = all
  .filter((exercise) => exercise.category === "stretching" || exercise.category === "cardio")
  .map(toRow)
  .sort((left, right) => (left.id < right.id ? -1 : 1));

if (rows.length !== 137) throw new Error("expected 137 rows, got " + rows.length);

const values = rows.map(
  (row) =>
    "  (" +
    [
      sqlText(row.id),
      "NULL",
      sqlText(row.name),
      sqlText(row.muscle_group),
      sqlText(row.kind),
      sqlText(row.video_url),
      sqlText(CREATED_AT),
      sqlText(row.name_de),
      sqlText(JSON.stringify(row.instructions)),
      "'[]'",
      String(row.image_count),
      sqlText(JSON.stringify(row.muscles)),
      sqlText(row.equipment),
      sqlText(row.measure),
    ].join(", ") +
    ")",
);

const corrections = [
  "-- yuhonas/free-exercise-db #52 (merged upstream): the one-arm swing had no steps.",
  "UPDATE exercises SET instructions = " +
    sqlText(
      JSON.stringify([
        "Stand with feet about shoulder-width apart and place a kettlebell on the floor slightly ahead of you. Hinge at the hips, keep your back neutral, and grasp the handle with one hand.",
        "Hike the kettlebell back between your legs, then drive through your feet and extend your hips to send it forward. Keep the working arm long and let the bell rise to about chest height without lifting it with your shoulder.",
        "As the bell falls, hinge at the hips and guide it back between your legs. Repeat with control, then switch hands after the set.",
      ]),
    ) +
    ", instructions_de = " +
    sqlText(
      JSON.stringify([
        "Stell dich etwa schulterbreit hin, die Kettlebell steht leicht vor dir auf dem Boden. Beug dich aus der Hüfte, halte den Rücken neutral und greif den Griff mit einer Hand.",
        "Schwing die Kettlebell zwischen den Beinen nach hinten, drück dich dann über die Füße ab und streck die Hüfte, sodass sie nach vorn schwingt. Der Arm bleibt lang, die Kettlebell steigt etwa auf Brusthöhe, ohne dass du sie mit der Schulter hebst.",
        "Wenn sie fällt, beug dich wieder aus der Hüfte und führ sie zwischen die Beine zurück. Wiederhole kontrolliert und wechsle nach dem Satz die Hand.",
      ]),
    ) +
    " WHERE id = 'one-arm-kettlebell-swings' AND user_id IS NULL AND instructions = '[]';",
  "-- #58 (merged upstream): balance over the whole foot, finish upright instead of leaning back.",
  "UPDATE exercises SET instructions = json_set(instructions," +
    " '$[0]', 'With a barbell on the floor close to the shins, take a wide snatch grip. Set your feet so you are balanced across each whole foot, brace your trunk, and position your shoulders over the bar with your arms long.'," +
    " '$[1]', 'Begin the first pull by pushing against the floor through the whole foot and extending your knees. Keep the bar close and maintain roughly the same back angle until it passes the knees.'," +
    " '$[3]', 'Finish the leg and hip drive with your body extending approximately vertically rather than leaning back. Keep the bar close; a slight elbow bend near the top can help maintain that path.')," +
    " instructions_de = json_set(instructions_de," +
    " '$[0]', 'Stell eine Langhantel nah an den Schienbeinen auf den Boden und nimm den breiten Snatch-Griff. Stell die Füße so, dass dein Gewicht auf dem ganzen Fuß liegt, spann den Rumpf an und bring die Schultern über die Stange, die Arme sind lang.'," +
    " '$[1]', 'Beginn den ersten Zug, indem du dich über den ganzen Fuß vom Boden wegdrückst und die Knie streckst. Halte die Stange nah am Körper und den Rückenwinkel etwa gleich, bis sie die Knie passiert.'," +
    " '$[3]', 'Beende den Schub aus Beinen und Hüfte mit einem etwa senkrecht gestreckten Körper, ohne dich nach hinten zu lehnen. Halte die Stange nah; leicht gebeugte Ellenbogen oben helfen, die Bahn zu halten.')" +
    " WHERE id = 'snatch-pull' AND user_id IS NULL AND json_array_length(instructions) = 4;",
  "-- #57: the crunch needs an exercise ball, which the catalog keeps as NULL (0029).",
  "UPDATE exercises SET equipment = NULL WHERE id = 'crunch-legs-on-exercise-ball' AND user_id IS NULL;",
  '-- #60: "Wind Sprints" describes alternating hanging knee raises; one step ended in a stray 3.',
  "UPDATE exercises SET name = 'Alternating Hanging Knee Raises', name_de = 'Hängendes Knieheben im Wechsel'," +
    " instructions = json_set(instructions, '$[1]', 'Raise one knee while keeping your trunk steady and avoiding a swing.')," +
    " instructions_de = json_set(instructions_de, '$[1]', 'Heb ein Knie, halte den Rumpf ruhig und schwing nicht.')" +
    " WHERE id = 'wind-sprints' AND user_id IS NULL;",
];

const sql =
  "-- Generated by scripts/seed-exercises-rest.mjs from free-exercise-db @ fe40028d (stretching and\n" +
  "-- cardio, skipped by 0002) and data/exercises-stretching-cardio.de.json. Do not edit.\n" +
  "-- Images: run scripts/upload-catalog-images.sh before applying this migration remotely.\n" +
  "INSERT INTO exercises (id, user_id, name, muscle_group, kind, video_url, created_at, name_de,\n" +
  "  instructions, instructions_de, image_count, muscles, equipment, measure) VALUES\n" +
  values.join(",\n") +
  "\nON CONFLICT (id) DO UPDATE SET name = excluded.name, muscle_group = excluded.muscle_group,\n" +
  "  kind = excluded.kind, video_url = excluded.video_url, name_de = excluded.name_de,\n" +
  "  instructions = excluded.instructions, image_count = excluded.image_count,\n" +
  "  muscles = excluded.muscles, equipment = excluded.equipment, measure = excluded.measure\n" +
  "WHERE exercises.user_id IS NULL;\n\n" +
  corrections.join("\n") +
  "\n";

writeFileSync(new URL("../migrations/0043_catalog_stretching_cardio.sql", import.meta.url), sql);
writeFileSync(
  new URL("../data/catalog-images-0043.txt", import.meta.url),
  rows
    .flatMap((row) =>
      Array.from({ length: row.image_count }, (_, n) => {
        const source = all.find((exercise) => slug(exercise.id) === row.id).images[n];

        return row.id + "/" + n + ".jpg " + source;
      }),
    )
    .join("\n") + "\n",
);
console.warn("wrote " + rows.length + " rows");
