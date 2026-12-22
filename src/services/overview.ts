import { listPlans } from "../db/plans";
import { listSessions } from "../db/sessions";
import { addDays, berlinToday } from "../domain/dates";
import type { Locale } from "../domain/locale";
import { stravaConfig } from "../strava-config";
import type { StravaEnv } from "../strava-config";
import { bodyweightTrendFor } from "./bodyweight";
import { lastSummary, planSummary, weekSummary, weightSummary } from "./overview-parts";
import type { OverviewLast, OverviewPlan, OverviewWeight } from "./overview-parts";
import { weekStatsFor } from "./stats";
import { stravaConnectionView } from "./strava-export";

export type { OverviewLast, OverviewPlan, OverviewWeight } from "./overview-parts";

/** The signed-in user's own training at a glance; every field is data they may already read. */
export interface DashboardOverview {
  readonly today: string;
  readonly plans: readonly OverviewPlan[];
  readonly week: Readonly<{ strength: number; bike: number; swim: number }> | undefined;
  readonly last: OverviewLast | undefined;
  readonly weight: OverviewWeight | undefined;
  /** Absent while the deployment has no Strava client, or none is connected. */
  readonly strava: Readonly<{ connected: boolean; connectedAt: string | null }> | undefined;
}

/** The overview reads the database and, when enabled, the Strava connection state. */
type OverviewEnv = Readonly<{ DB: Readonly<D1Database> } & StravaEnv>;

/** Own plans, sessions and stats only; the dashboard never reads another user's rows. */
export async function dashboardOverview(
  env: OverviewEnv,
  userId: string,
  now: number,
  locale: Locale,
): Promise<DashboardOverview> {
  const db = env.DB;
  const today = berlinToday(now);
  const stravaOn = stravaConfig(env) !== undefined;

  const [plans, sessions, weeks, trend, strava] = await Promise.all([
    listPlans(db, userId, today, addDays(today, 56), locale),
    listSessions(db, userId, { limit: 1, include: "swim" }, locale),
    weekStatsFor(db, userId, now, { weeks: 1 }),
    bodyweightTrendFor(db, userId, now, 4),
    stravaConnectionView(db, userId, stravaOn),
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
    strava: stravaOn
      ? { connected: strava.connected, connectedAt: strava.connected_at }
      : undefined,
  };
}
