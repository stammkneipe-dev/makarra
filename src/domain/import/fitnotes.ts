import {
  cell,
  dayOf,
  distanceMetres,
  firstColumn,
  headerIndex,
  numberOf,
  secondsOf,
} from "./columns";
import type { CsvRow } from "./csv";
import type { ImportedExercise, ImportedSet, ImportedWorkout, ImportParseResult } from "./types";

const LBS_TO_KG = 0.45359237;

/**
 * The FitNotes export, one row per set. FitNotes writes:
 * Date,Exercise,Category,Weight (kg),Weight (lbs),Reps,Distance (km),Distance (mi),Time,Notes
 * Date and Exercise are required. FitNotes has no workout id, so one calendar day is one workout.
 * Weight is in whichever column the app was set to; km and miles have a column each.
 */
interface FitNotesColumns {
  readonly date: number;
  readonly exercise: number;
  readonly weightKg: number | undefined;
  readonly weightLbs: number | undefined;
  readonly reps: number | undefined;
  readonly distanceKm: number | undefined;
  readonly distanceMi: number | undefined;
  readonly time: number | undefined;
}

function fitNotesColumns(header: readonly string[]): FitNotesColumns | undefined {
  const date = headerIndex(header, "date");
  const exercise = headerIndex(header, "exercise");

  if (date === undefined || exercise === undefined) return undefined;

  return {
    date,
    exercise,
    weightKg: firstColumn(header, "weight (kg)"),
    weightLbs: firstColumn(header, "weight (lbs)"),
    reps: firstColumn(header, "reps"),
    distanceKm: firstColumn(header, "distance (km)"),
    distanceMi: firstColumn(header, "distance (mi)"),
    time: firstColumn(header, "time"),
  };
}

function weightKg(row: CsvRow, columns: Readonly<FitNotesColumns>): number {
  const kg = numberOf(cell(row, columns.weightKg));

  if (kg !== undefined) return kg;

  const lbs = numberOf(cell(row, columns.weightLbs));

  return lbs === undefined ? 0 : Math.round(lbs * LBS_TO_KG * 100) / 100;
}

function fitNotesSet(row: CsvRow, columns: Readonly<FitNotesColumns>): ImportedSet | undefined {
  const reps = numberOf(cell(row, columns.reps)) ?? 0;
  const durationSeconds = secondsOf(cell(row, columns.time));
  const kilometres = distanceMetres(cell(row, columns.distanceKm), "km");
  const miles = distanceMetres(cell(row, columns.distanceMi), "mi");
  const distanceM = kilometres ?? miles;

  if (reps <= 0 && durationSeconds === undefined && distanceM === null) return undefined;

  return {
    reps,
    weightKg: weightKg(row, columns),
    durationSeconds: durationSeconds ?? null,
    distanceM,
  };
}

interface PendingWorkout {
  readonly performedOn: string;
  readonly exercises: Map<string, ImportedSet[]>;
}

// oxlint-disable-next-line typescript/prefer-readonly-parameter-types -- pending rows are the parser's local accumulator; only the readonly ImportedWorkout leaves it.
function finalize(workout: Readonly<PendingWorkout>): ImportedWorkout {
  const exercises: ImportedExercise[] = [];

  for (const [name, sets] of workout.exercises) exercises.push({ name, warmupSets: [], sets });

  return {
    sourceId: workout.performedOn,
    performedOn: workout.performedOn,
    title: "FitNotes",
    notes: null,
    exercises,
  };
}

interface Collected {
  readonly workouts: Map<string, PendingWorkout>;
  readonly skippedRows: number;
}

function collectFitNotes(data: readonly CsvRow[], columns: Readonly<FitNotesColumns>): Collected {
  const workouts = new Map<string, PendingWorkout>();
  let skippedRows = 0;

  for (const row of data) {
    const performedOn = dayOf(cell(row, columns.date));
    const name = cell(row, columns.exercise).trim();
    const set = fitNotesSet(row, columns);

    if (performedOn === undefined || name === "" || set === undefined) {
      skippedRows += 1;
      continue;
    }

    let workout = workouts.get(performedOn);

    if (workout === undefined) {
      workout = { performedOn, exercises: new Map() };
      workouts.set(performedOn, workout);
    }

    const sets = workout.exercises.get(name) ?? [];

    if (!workout.exercises.has(name)) workout.exercises.set(name, sets);

    sets.push(set);
  }

  return { workouts, skippedRows };
}

export function parseFitNotes(rows: readonly CsvRow[]): ImportParseResult {
  const [header, ...data] = rows;

  if (header === undefined) return { ok: false, message: "Die Datei ist leer." };

  const columns = fitNotesColumns(header);

  if (columns === undefined)
    return {
      ok: false,
      message: "Das sieht nicht nach einem FitNotes-Export aus: Date oder Exercise fehlt.",
    };

  const collected = collectFitNotes(data, columns);
  const parsedWorkouts: ImportedWorkout[] = [];

  for (const workout of collected.workouts.values()) parsedWorkouts.push(finalize(workout));

  return {
    ok: true,
    file: {
      source: "fitnotes",
      workouts: parsedWorkouts,
      skippedRows: collected.skippedRows,
    },
  };
}
