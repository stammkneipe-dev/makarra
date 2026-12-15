import { cell, dayOf, distanceMetres, firstColumn, headerIndex, numberOf } from "./columns";
import type { CsvRow } from "./csv";
import type { ImportedExercise, ImportedSet, ImportedWorkout, ImportParseResult } from "./types";

/**
 * The Strong export, one row per set. Strong writes:
 * Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,
 * Workout Notes,RPE
 * A newer Strong version adds units to the headers: Weight (kg) and Distance (meters). Date,
 * Exercise Name and Set Order are required. Strong has no warm-up flag, every set is a work set.
 * Hevy accepts this layout too, and the Hevy help centre documents that Strong weights must be kg.
 */
interface StrongColumns {
  readonly date: number;
  readonly workout: number;
  readonly exercise: number;
  readonly setOrder: number;
  readonly weight: number | undefined;
  readonly reps: number | undefined;
  readonly distance: number | undefined;
  readonly distanceUnit: "km" | "m";
  readonly seconds: number | undefined;
  readonly workoutNotes: number | undefined;
}

function strongColumns(header: readonly string[]): StrongColumns | undefined {
  const date = headerIndex(header, "date");
  const workout = headerIndex(header, "workout name");
  const exercise = headerIndex(header, "exercise name");
  const setOrder = headerIndex(header, "set order");

  if (
    date === undefined ||
    workout === undefined ||
    exercise === undefined ||
    setOrder === undefined
  )
    return undefined;

  const distanceMeters = firstColumn(header, "distance (meters)");

  return {
    date,
    workout,
    exercise,
    setOrder,
    weight: firstColumn(header, "weight (kg)", "weight"),
    reps: firstColumn(header, "reps"),
    distance: firstColumn(header, "distance (meters)", "distance"),
    distanceUnit: distanceMeters === undefined ? "km" : "m",
    seconds: firstColumn(header, "seconds"),
    workoutNotes: firstColumn(header, "workout notes"),
  };
}

interface PendingSet {
  readonly order: number;
  readonly set: ImportedSet;
}

interface PendingWorkout {
  readonly sourceId: string;
  readonly performedOn: string;
  readonly title: string;
  readonly notes: string | null;
  readonly exercises: Map<string, PendingSet[]>;
}

interface Collected {
  readonly workouts: Map<string, PendingWorkout>;
  readonly skippedRows: number;
}

function strongSet(row: CsvRow, columns: Readonly<StrongColumns>): ImportedSet | undefined {
  const reps = numberOf(cell(row, columns.reps)) ?? 0;
  const weightKg = numberOf(cell(row, columns.weight)) ?? 0;
  const durationSeconds = numberOf(cell(row, columns.seconds));
  const distanceM = distanceMetres(cell(row, columns.distance), columns.distanceUnit);

  if (reps <= 0 && durationSeconds === undefined && distanceM === null) return undefined;

  return { reps, weightKg, durationSeconds: durationSeconds ?? null, distanceM };
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- pending rows are the parser's local accumulator; only the readonly ImportedWorkout leaves it.
function finalize(workout: Readonly<PendingWorkout>): ImportedWorkout {
  const exercises: ImportedExercise[] = [];

  for (const [name, pending] of workout.exercises) {
    exercises.push({
      name,
      warmupSets: [],
      sets: pending.toSorted((left, right) => left.order - right.order).map((entry) => entry.set),
    });
  }

  return {
    sourceId: workout.sourceId,
    performedOn: workout.performedOn,
    title: workout.title,
    notes: workout.notes,
    exercises,
  };
}

function collectStrong(data: readonly CsvRow[], columns: Readonly<StrongColumns>): Collected {
  const workouts = new Map<string, PendingWorkout>();
  let skippedRows = 0;

  for (const row of data) {
    const date = cell(row, columns.date).trim();
    const title = cell(row, columns.workout).trim();
    const name = cell(row, columns.exercise).trim();
    const performedOn = dayOf(date);
    const set = strongSet(row, columns);

    if (performedOn === undefined || name === "" || set === undefined) {
      skippedRows += 1;
      continue;
    }

    const sourceId = date + "|" + title;
    let workout = workouts.get(sourceId);

    if (workout === undefined) {
      const workoutNotes = cell(row, columns.workoutNotes).trim();

      workout = {
        sourceId,
        performedOn,
        title,
        notes: workoutNotes === "" ? (title === "" ? null : title) : workoutNotes,
        exercises: new Map(),
      };
      workouts.set(sourceId, workout);
    }

    const pending = workout.exercises.get(name) ?? [];

    if (!workout.exercises.has(name)) workout.exercises.set(name, pending);

    pending.push({
      order: numberOf(cell(row, columns.setOrder)) ?? Number.MAX_SAFE_INTEGER,
      set,
    });
  }

  return { workouts, skippedRows };
}

export function parseStrong(rows: readonly CsvRow[]): ImportParseResult {
  const [header, ...data] = rows;

  if (header === undefined) return { ok: false, message: "Die Datei ist leer." };

  const columns = strongColumns(header);

  if (columns === undefined)
    return {
      ok: false,
      message:
        "Das sieht nicht nach einem Strong-Export aus: Date, Workout Name, Exercise Name oder Set Order fehlt.",
    };

  const collected = collectStrong(data, columns);
  const workouts: ImportedWorkout[] = [];

  for (const workout of collected.workouts.values()) workouts.push(finalize(workout));

  return { ok: true, file: { source: "strong", workouts, skippedRows: collected.skippedRows } };
}
