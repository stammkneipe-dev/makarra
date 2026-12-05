import type { z } from "zod";
import type { Locale } from "../domain/locale";
import type { NewProgramWorkout } from "../domain/programs";
import { displayNameColumn, displayNameJoin } from "./exercise-display";
import { PROGRAM_SELECT, WORKOUT_SELECT } from "./program-select";
import {
  programExerciseRowSchema,
  programRowSchema,
  programWorkoutRowSchema,
} from "../program-row-schemas";
import type {
  Program,
  ProgramEquipment,
  ProgramExercise,
  ProgramExperience,
  ProgramWorkout,
} from "../program-types";

export interface ProgramFields {
  readonly title: string;
  readonly description: string | null;
  readonly experience: ProgramExperience;
  readonly equipment: ProgramEquipment;
  readonly sessions_per_week: number;
  readonly weeks: number;
  readonly deload_week: number | null;
  readonly deload_load_percent: number;
}

export interface NewProgram extends ProgramFields {
  readonly id: string;
  readonly userId: string;
  readonly clientRequestId: string | null;
  readonly workouts: readonly NewProgramWorkout[];
  readonly nowIso: string;
}

/** Built-in first by position, then the user's own, oldest first. */
const PROGRAM_ORDER = " ORDER BY p.user_id IS NOT NULL, p.position, p.created_at, p.id";

async function loadWorkouts(
  db: Readonly<D1Database>,
  programIds: readonly string[],
  locale: Locale,
): Promise<Map<string, ProgramWorkout[]>> {
  const ids = JSON.stringify(programIds);

  const [workoutResult, exerciseResult] = await Promise.all([
    db.prepare(WORKOUT_SELECT).bind(ids, locale).all(),
    db
      .prepare(
        "SELECT pe.id, pe.workout_id, pe.exercise_id, pe.position, pe.sets, pe.reps, pe.rest_seconds," +
          " pe.duration_s, pe.distance_m, pe.level, pe.main, pe.progression, pe.warmup_sets, pe.notes, pe.superset," +
          " e.name AS exercise_name, e.name_de AS exercise_name_de," +
          displayNameColumn(2) +
          " FROM program_exercises pe" +
          " JOIN exercises e ON e.id = pe.exercise_id JOIN program_workouts pw ON pw.id = pe.workout_id" +
          displayNameJoin(2) +
          " WHERE pw.program_id IN (SELECT value FROM json_each(?1)) ORDER BY pe.position",
      )
      .bind(ids, locale)
      .all(),
  ]);

  const byWorkout = new Map<string, ProgramExercise[]>();

  for (const raw of exerciseResult.results) {
    const { workout_id: workoutId, ...exercise } = programExerciseRowSchema.parse(raw);
    const list = byWorkout.get(workoutId) ?? [];

    list.push(exercise);
    byWorkout.set(workoutId, list);
  }

  const byProgram = new Map<string, ProgramWorkout[]>();

  for (const raw of workoutResult.results) {
    const { program_id: programId, ...workout } = programWorkoutRowSchema.parse(raw);
    const list = byProgram.get(programId) ?? [];

    list.push({ ...workout, exercises: byWorkout.get(workout.id) ?? [] });
    byProgram.set(programId, list);
  }

  return byProgram;
}

async function programsWhere(
  db: Readonly<D1Database>,
  where: string,
  values: readonly string[],
  locale: Locale,
): Promise<Program[]> {
  const result = await db
    .prepare(PROGRAM_SELECT + " WHERE " + where + PROGRAM_ORDER)
    .bind(locale, ...values)
    .all();

  const rows: z.infer<typeof programRowSchema>[] = [];

  for (const raw of result.results) rows.push(programRowSchema.parse(raw));

  const workouts =
    rows.length === 0
      ? new Map<string, ProgramWorkout[]>()
      : await loadWorkouts(
          db,
          rows.map((row) => row.id),
          locale,
        );

  const programs: Program[] = [];

  for (const { user_id: owner, ...row } of rows)
    programs.push({ ...row, builtin: owner === null, workouts: workouts.get(row.id) ?? [] });

  return programs;
}

/**
 * Listed built-in programs, unlisted ones the user holds a code grant for, and the user's own.
 * locale picks display_title and display_description; German shows the stored texts.
 */
export function listPrograms(
  db: Readonly<D1Database>,
  userId: string,
  locale: Locale = "de",
): Promise<Program[]> {
  const where =
    "(p.user_id IS NULL AND (p.listed = 1 OR EXISTS (SELECT 1 FROM program_grants g" +
    " WHERE g.program_id = p.id AND g.user_id = ?2))) OR p.user_id = ?2";

  return programsWhere(db, where, [userId], locale);
}

export function ownPrograms(db: Readonly<D1Database>, userId: string): Promise<Program[]> {
  return programsWhere(db, "p.user_id = ?2", [userId], "de");
}

/** A built-in program or one of the user's own. */
export async function findProgram(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  locale: Locale = "de",
): Promise<Program | undefined> {
  const where = "(p.user_id IS NULL OR p.user_id = ?2) AND p.id = ?3";
  const [program] = await programsWhere(db, where, [userId, id], locale);

  return program;
}

export async function findProgramByRequest(
  db: Readonly<D1Database>,
  clientRequestId: string,
  userId: string,
  locale: Locale = "de",
): Promise<Program | undefined> {
  const where = "p.user_id = ?2 AND p.client_request_id = ?3";
  const [program] = await programsWhere(db, where, [userId, clientRequestId], locale);

  return program;
}

function workoutStatements(
  db: Readonly<D1Database>,
  programId: string,
  workouts: readonly NewProgramWorkout[],
): D1PreparedStatement[] {
  return workouts.flatMap((workout, index) => {
    const workoutId = crypto.randomUUID();

    return [
      db
        .prepare(
          "INSERT INTO program_workouts (id, program_id, position, title) VALUES (?1, ?2, ?3, ?4)",
        )
        .bind(workoutId, programId, index + 1, workout.title),
      ...workout.exercises.map((exercise, position) =>
        db
          .prepare(
            "INSERT INTO program_exercises (id, workout_id, exercise_id, position, sets, reps," +
              " rest_seconds, duration_s, distance_m, level, main, progression, warmup_sets, notes," +
              " superset) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13, ?14, ?15)",
          )
          .bind(
            crypto.randomUUID(),
            workoutId,
            exercise.exercise_id,
            position + 1,
            exercise.sets,
            exercise.reps,
            exercise.rest_seconds,
            exercise.duration_s,
            exercise.distance_m,
            exercise.level,
            exercise.main ? 1 : 0,
            JSON.stringify(exercise.progression),
            JSON.stringify(exercise.warmup_sets),
            exercise.notes,
            exercise.superset,
          ),
      ),
    ];
  });
}

/** One batch, so the program, its workouts, and its exercises land together or not at all. */
export async function insertProgram(
  db: Readonly<D1Database>,
  program: Readonly<NewProgram>,
): Promise<void> {
  await db.batch([
    db
      .prepare(
        "INSERT INTO programs (id, user_id, client_request_id, title, description, experience," +
          " equipment, sessions_per_week, weeks, deload_week, deload_load_percent, created_at," +
          " updated_at) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?12)",
      )
      .bind(
        program.id,
        program.userId,
        program.clientRequestId,
        program.title,
        program.description,
        program.experience,
        program.equipment,
        program.sessions_per_week,
        program.weeks,
        program.deload_week,
        program.deload_load_percent,
        program.nowIso,
      ),
    ...workoutStatements(db, program.id, program.workouts),
  ]);
}

/** Updates an own program; a given workout list replaces the old one in the same batch. */
export async function updateProgram(
  db: Readonly<D1Database>,
  id: string,
  fields: Readonly<ProgramFields>,
  workouts: readonly NewProgramWorkout[] | undefined,
  nowIso: string,
): Promise<void> {
  const update = db
    .prepare(
      "UPDATE programs SET title = ?2, description = ?3, experience = ?4, equipment = ?5," +
        " sessions_per_week = ?6, weeks = ?7, deload_week = ?8, deload_load_percent = ?9," +
        " updated_at = ?10 WHERE id = ?1 AND user_id IS NOT NULL",
    )
    .bind(
      id,
      fields.title,
      fields.description,
      fields.experience,
      fields.equipment,
      fields.sessions_per_week,
      fields.weeks,
      fields.deload_week,
      fields.deload_load_percent,
      nowIso,
    );

  const replace =
    workouts === undefined
      ? []
      : [
          db.prepare("DELETE FROM program_workouts WHERE program_id = ?1").bind(id),
          ...workoutStatements(db, id, workouts),
        ];

  await db.batch([update, ...replace]);
}

export async function deleteProgram(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<void> {
  await db.prepare("DELETE FROM programs WHERE id = ?1 AND user_id = ?2").bind(id, userId).run();
}

/** In a program or in a run's copy: either keeps the exercise from being deleted. */
export async function exerciseInProgram(
  db: Readonly<D1Database>,
  exerciseId: string,
): Promise<boolean> {
  const raw = await db
    .prepare(
      "SELECT 1 AS used WHERE EXISTS (SELECT 1 FROM program_exercises WHERE exercise_id = ?1)" +
        " OR EXISTS (SELECT 1 FROM program_run_exercises WHERE exercise_id = ?1)",
    )
    .bind(exerciseId)
    .first();

  return raw !== null;
}
