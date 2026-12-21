import type { Plan } from "../plan-types";
import type { TrendResponse } from "../trend-types";
import type { Session } from "../types";
import type { WeekStat } from "../week-types";

type DeepReadonly<T> = T extends readonly (infer U)[]
  ? readonly DeepReadonly<U>[]
  : T extends object
    ? { readonly [K in keyof T]: DeepReadonly<T[K]> }
    : T;

export interface OverviewPlan {
  readonly id: string;
  readonly title: string;
  readonly planned_on: string;
  readonly exercise_count: number;
  readonly set_count: number;
  readonly created_by_name: string | null;
}

export interface OverviewLast {
  readonly performed_on: string;
  readonly label: string;
  readonly detail: string;
}

export interface OverviewWeight {
  readonly latest: Readonly<{ measured_on: string; weight_kg: number }> | null;
  readonly delta_kg: number | null;
}

/** One plan as the dashboard lists it; no notes or foreign owner data. */
export function planSummary(plan: DeepReadonly<Plan>): OverviewPlan {
  let setCount = 0;

  for (const exercise of plan.exercises) setCount += exercise.sets.length;

  return {
    id: plan.id,
    title: plan.title,
    planned_on: plan.planned_on,
    exercise_count: plan.exercises.length,
    set_count: setCount,
    created_by_name: plan.created_by_name ?? null,
  };
}

export function lastSummary(last: DeepReadonly<Session> | undefined): OverviewLast | undefined {
  if (last === undefined) return undefined;

  return {
    performed_on: last.performed_on,
    label: last.type === "strength" ? "Kraft" : last.type === "bike" ? "Rad" : "Schwimmen",
    detail:
      last.type === "strength" ? last.exercises.length + " Übungen" : last.duration_min + " Min.",
  };
}

export function weekSummary(
  week: DeepReadonly<WeekStat> | undefined,
): Readonly<{ strength: number; bike: number; swim: number }> | null {
  if (week === undefined) return null;

  return { strength: week.strength_sessions, bike: week.bike_sessions, swim: week.swim_sessions };
}

export function weightSummary(trend: DeepReadonly<TrendResponse>): OverviewWeight {
  return { latest: trend.latest, delta_kg: trend.window_delta_kg };
}
