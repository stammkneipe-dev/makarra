import type { Plan } from "../plan-types";
import type { Session } from "../types";
import type { TrendResponse } from "../trend-types";
import type { WeekStat } from "../week-types";
import { listPlans } from "../db/plans";
import { listSessions } from "../db/sessions";
import { addDays, berlinToday } from "../domain/dates";
import type { Locale } from "../domain/locale";
import { bodyweightTrendFor } from "./bodyweight";
import { weekStatsFor } from "./stats";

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

/** The signed-in user's own training at a glance; every field is data they may already read. */
export interface DashboardOverview {
  readonly today: string;
  readonly plans: readonly OverviewPlan[];
  readonly week: Readonly<{ strength: number; bike: number; swim: number }> | undefined;
  readonly last: OverviewLast | undefined;
  readonly weight: OverviewWeight | undefined;
}

function planSummary(plan: DeepReadonly<Plan>): OverviewPlan {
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

function lastSummary(last: DeepReadonly<Session> | undefined): OverviewLast | undefined {
  if (last === undefined) return undefined;

  return {
    performed_on: last.performed_on,
    label: last.type === "strength" ? "Kraft" : last.type === "bike" ? "Rad" : "Schwimmen",
    detail:
      last.type === "strength" ? last.exercises.length + " Übungen" : last.duration_min + " Min.",
  };
}

function weekSummary(week: DeepReadonly<WeekStat> | undefined) {
  if (week === undefined) return null;

  return {
    strength: week.strength_sessions,
    bike: week.bike_sessions,
    swim: week.swim_sessions,
  };
}

function weightSummary(trend: DeepReadonly<TrendResponse>): OverviewWeight {
  return { latest: trend.latest, delta_kg: trend.window_delta_kg };
}

/** Own plans, sessions and stats only; the dashboard never reads another user's rows. */
export async function dashboardOverview(
  db: Readonly<D1Database>,
  userId: string,
  now: number,
  locale: Locale,
): Promise<DashboardOverview> {
  const today = berlinToday(now);

  const [plans, sessions, weeks, trend] = await Promise.all([
    listPlans(db, userId, today, addDays(today, 56), locale),
    listSessions(db, userId, { limit: 1, include: "swim" }, locale),
    weekStatsFor(db, userId, now, { weeks: 1 }),
    bodyweightTrendFor(db, userId, now, 4),
  ]);

  const planned: OverviewPlan[] = [];

  for (const plan of plans) if (plan.status === "planned") planned.push(planSummary(plan));

  const week = weekSummary(weeks?.weeks.at(-1));
  const last = lastSummary(sessions[0]);

  return {
    today,
    plans: planned,
    week: week ?? undefined,
    last,
    weight: weightSummary(trend),
  };
}
