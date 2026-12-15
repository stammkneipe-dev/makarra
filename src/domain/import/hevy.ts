import { cell, dayOf, distanceMetres, firstColumn, headerIndex, numberOf } from "./columns";
import type { CsvRow } from "./csv";
import type { ImportedExercise, ImportedSet, ImportedWorkout, ImportParseResult } from "./types";

/**
 * The Hevy workout export, one row per set. Hevy writes these columns:
 * title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,
 * set_type,weight_kg,reps,distance_km,duration_seconds,rpe
 * title, start_time, exercise_title and set_index are required; the rest is read when present.
 * set_type "warmup" marks a warm-up, every other type is a work set.
 */
interface HevyColumns {
  readonly title: number;
  readonly startTime: number;
  readonly exercise: number;
  readonly setIndex: number;
  readonly setType: number | undefined;
  readonly weight: number | undefined;
  readonly reps: number | undefined;
  readonly distanceKm: number | undefined;
  readonly durationSeconds: number | undefined;
}

function hevyColumns(header: readonly string[]): HevyColumns | undefined {
  const title = headerIndex(header, "title");
  const startTime = headerIndex(header, "start_time");
  const exercise = headerIndex(header, "exercise_title");
  const setIndex = headerIndex(header, "set_index");

  if (
    title === undefined ||
    startTime === undefined ||
    exercise === undefined ||
    setIndex === undefined
  )
    return undefined;

  return {
    title,
    startTime,
    exercise,
    setIndex,
    setType: firstColumn(header, "set_type"),
    weight: firstColumn(header, "weight_kg"),
    reps: firstColumn(header, "reps"),
    distanceKm: firstColumn(header, "distance_km"),
    durationSeconds: firstColumn(header, "duration_seconds"),
  };
}

interface PendingSet {
  readonly order: number;
  readonly warmup: boolean;
  readonly set: ImportedSet;
}

interface PendingWorkout {
  readonly sourceId: string;
  readonly performedOn: string;
  readonly title: string;
  readonly exercises: Map<string, PendingSet[]>;
}

function hevySet(row: CsvRow, columns: Readonly<HevyColumns>): ImportedSet | undefined {
  const reps = numberOf(cell(row, columns.reps)) ?? 0;
  const weightKg = numberOf(cell(row, columns.weight)) ?? 0;
  const durationSeconds = numberOf(cell(row, columns.durationSeconds));
  const distanceM = distanceMetres(cell(row, columns.distanceKm), "km");

  if (reps <= 0 && durationSeconds === undefined && distanceM === null) return undefined;

  return { reps, weightKg, durationSeconds: durationSeconds ?? null, distanceM };
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- pending rows are the parser's local accumulator; only the readonly ImportedWorkout leaves it.
function finalize(workout: Readonly<PendingWorkout>): ImportedWorkout {
  const exercises: ImportedExercise[] = [];

  for (const [name, pending] of workout.exercises) {
    const ordered = pending.toSorted((left, right) => left.order - right.order);

    exercises.push({
      name,
      warmupSets: ordered.flatMap((entry) => (entry.warmup ? [entry.set] : [])),
      sets: ordered.flatMap((entry) => (entry.warmup ? [] : [entry.set])),
    });
  }

  return {
    sourceId: workout.sourceId,
    performedOn: workout.performedOn,
    title: workout.title,
    notes: workout.title === "" ? null : workout.title,
    exercises,
  };
}

interface Collected {
  readonly workouts: Map<string, PendingWorkout>;
  readonly skippedRows: number;
}

function collectHevy(data: readonly CsvRow[], columns: Readonly<HevyColumns>): Collected {
  const workouts = new Map<string, PendingWorkout>();
  let skippedRows = 0;

  for (const row of data) {
    const startTime = cell(row, columns.startTime).trim();
    const title = cell(row, columns.title).trim();
    const name = cell(row, columns.exercise).trim();
    const performedOn = dayOf(startTime);
    const set = hevySet(row, columns);

    if (performedOn === undefined || name === "" || set === undefined) {
      skippedRows += 1;
      continue;
    }

    const sourceId = startTime + "|" + title;
    let workout = workouts.get(sourceId);

    if (workout === undefined) {
      workout = { sourceId, performedOn, title, exercises: new Map() };
      workouts.set(sourceId, workout);
    }

    const pending = workout.exercises.get(name) ?? [];

    if (!workout.exercises.has(name)) workout.exercises.set(name, pending);

    pending.push({
      order: numberOf(cell(row, columns.setIndex)) ?? Number.MAX_SAFE_INTEGER,
      warmup: cell(row, columns.setType).trim().toLowerCase() === "warmup",
      set,
    });
  }

  return { workouts, skippedRows };
}

export function parseHevy(rows: readonly CsvRow[]): ImportParseResult {
  const [header, ...data] = rows;

  if (header === undefined) return { ok: false, message: "Die Datei ist leer." };

  const columns = hevyColumns(header);

  if (columns === undefined)
    return {
      ok: false,
      message:
        "Das sieht nicht nach einem Hevy-Export aus: title, start_time, exercise_title oder set_index fehlt.",
    };

  const collected = collectHevy(data, columns);
  const workouts: ImportedWorkout[] = [];

  for (const workout of collected.workouts.values()) workouts.push(finalize(workout));

  return { ok: true, file: { source: "hevy", workouts, skippedRows: collected.skippedRows } };
}
