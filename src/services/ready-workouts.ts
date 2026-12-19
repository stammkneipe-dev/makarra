import type { z } from "zod";
import { findPlan, findPlanByRequest, insertPlan } from "../db/plans";
import { findReadyWorkout } from "../db/ready-workouts";
import type { Locale } from "../domain/locale";
import type { planCreateSchema } from "../plan-schemas";
import type { readyWorkoutPlanSchema } from "../ready-workout-schemas";
import type { ReadyWorkoutExercise } from "../ready-workout-types";
import type { Plan } from "../types";
import type { PreparedPlan } from "./plans";
import { preparePlan } from "./plans";
import { notFound } from "./training";

type PlanBody = z.infer<typeof readyWorkoutPlanSchema>;

type PlanCreate = z.infer<typeof planCreateSchema>;

export type ReadyPlan =
  | { readonly ok: true; readonly replay: boolean; readonly plan: Plan | undefined }
  | Extract<PreparedPlan, { ok: false }>;

/** The plan body a ready workout stands for: its sets as targets, holds as duration_s. */
function planExercises(
  workout: Readonly<{ readonly exercises: readonly Readonly<ReadyWorkoutExercise>[] }>,
): PlanCreate["exercises"][number][] {
  const exercises: PlanCreate["exercises"][number][] = [];

  for (const exercise of workout.exercises) {
    const target =
      exercise.duration_s === null
        ? { reps: exercise.reps, rest_seconds: exercise.rest_seconds }
        : { duration_s: exercise.duration_s, rest_seconds: exercise.rest_seconds };

    exercises.push({
      exercise_id: exercise.exercise_id,
      sets: Array.from({ length: exercise.sets }, () => target),
    });
  }

  return exercises;
}

/**
 * POST /api/ready-workouts/:id/plan: a normal plan on planned_on with the workout's targets, so
 * the apps start it like any plan. A repeated client_request_id returns the same plan.
 */
export async function planReadyWorkout(
  db: Readonly<D1Database>,
  id: string,
  body: Readonly<PlanBody>,
  userId: string,
  locale: Locale,
): Promise<ReadyPlan> {
  const requestId = body.client_request_id;

  const replay =
    requestId === undefined ? undefined : await findPlanByRequest(db, requestId, userId, locale);

  if (replay !== undefined) return { ok: true, replay: true, plan: replay };

  const workout = await findReadyWorkout(db, id, locale);

  if (workout === undefined) return { ok: false, status: 404, body: notFound("ready workout") };

  const prepared = await preparePlan(
    db,
    {
      planned_on: body.planned_on,
      title: workout.display_title,
      client_request_id: requestId,
      exercises: planExercises(workout),
    },
    userId,
  );

  if (!prepared.ok) return prepared;

  await insertPlan(db, prepared.plan);

  return { ok: true, replay: false, plan: await findPlan(db, prepared.plan.id, userId, locale) };
}
