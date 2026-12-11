import type { z } from "zod";
import type { NewPlanSet } from "../db/plans";
import { generateRoutinePlans } from "../db/routines";
import type { NewTemplate, NewTemplateExercise } from "../db/templates";
import { berlinToday } from "../domain/dates";
import type { Locale } from "../domain/locale";
import type { Interval } from "../domain/set-kind";
import { WARMUP_REST_SECONDS } from "../domain/warmups";
import type { templateCreateSchema } from "../template-schemas";
import type { Clock } from "./training";

type TemplateCreate = z.infer<typeof templateCreateSchema>;

/** A routine plans itself right away, so the next days show up without waiting for the cron. */
export async function planRoutine(
  db: Readonly<D1Database>,
  isRoutine: boolean,
  userId: string,
  clock: Clock,
  locale: Locale,
): Promise<void> {
  if (!isRoutine) return;

  const now = clock();

  await generateRoutinePlans(db, userId, berlinToday(now), new Date(now).toISOString(), locale);
}

export function isActiveRoutine(
  template: { readonly paused: boolean; readonly weekdays: readonly number[] } | undefined,
): boolean {
  return template !== undefined && !template.paused && template.weekdays.length > 0;
}

export function newTemplate(
  body: Readonly<TemplateCreate>,
  exercises: readonly NewTemplateExercise[],
  userId: string,
): NewTemplate {
  return {
    id: crypto.randomUUID(),
    userId,
    clientRequestId: body.client_request_id ?? null,
    title: body.title,
    notes: body.notes ?? null,
    weekdays: body.weekdays ?? [],
    weights: body.weights ?? "progressive",
    paused: body.paused ?? false,
    exercises,
    nowIso: new Date().toISOString(),
  };
}

const SESSION_REST_SECONDS = 120;

type LoggedSet = Interval & {
  readonly reps: number;
  readonly weight_kg: number;
  readonly warmup: boolean;
};

type LoggedEntry = {
  readonly exercise_id: string;
  readonly notes: string | null;
  readonly superset: number | null;
  readonly warmup_sets: readonly LoggedSet[];
  readonly sets: readonly LoggedSet[];
};

/**
 * A strength set keeps reps and weight; a cardio set keeps its interval and, like a cardio plan
 * target, has no weight. A time set keeps its hold and a plate it was held with.
 */
function templateSet(set: LoggedSet): NewPlanSet {
  const interval = set.duration_s !== null;

  return {
    reps: set.reps,
    weight_kg: !interval || set.weight_kg > 0 ? set.weight_kg : null,
    rest_seconds: set.warmup ? WARMUP_REST_SECONDS : SESSION_REST_SECONDS,
    duration_s: set.duration_s,
    distance_m: set.distance_m,
    level: set.level,
    warmup: set.warmup,
  };
}

/**
 * Each logged exercise in order, one template set per logged set, warm-ups included. An exercise
 * without a work set is left out: a template exercise needs at least one.
 */
export function sessionExercises(entries: readonly LoggedEntry[]): NewTemplateExercise[] {
  const exercises: NewTemplateExercise[] = [];

  for (const entry of entries) {
    if (entry.sets.length === 0) continue;

    exercises.push({
      exercise_id: entry.exercise_id,
      notes: entry.notes,
      superset: entry.superset,
      warmup_sets: entry.warmup_sets.map(templateSet),
      sets: entry.sets.map(templateSet),
    });
  }

  return exercises;
}
