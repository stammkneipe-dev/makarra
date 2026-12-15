import { findProfile } from "../db/account";
import { strengthSetsInWindow } from "../db/progression";
import { sessionDayCounts } from "../db/stats";
import { berlinToday, weekWindow } from "../domain/dates";
import { trainingDays } from "../domain/heatmap";
import type { Locale } from "../domain/locale";
import { milestones } from "../domain/milestones";
import { progressionOverview } from "../domain/progression-overview";
import { weekStats } from "../domain/weeks";
import type { ProgressionOverview, WeeksResponse } from "../types";

/** The ISO weeks ending with the current Berlin week; target defaults to the profile's. */
export async function weekStatsFor(
  db: Readonly<D1Database>,
  userId: string,
  now: number,
  query: Readonly<{ weeks: number; target?: number | undefined }>,
): Promise<WeeksResponse | undefined> {
  const profile = await findProfile(db, userId);

  if (profile === undefined) return undefined;

  const target = query.target ?? profile.weekly_strength_target;
  const today = berlinToday(now);
  const spans = weekWindow(today, query.weeks);
  const from = spans.at(0)?.week_start ?? "";
  const to = spans.at(-1)?.week_end ?? "";
  const days = await sessionDayCounts(db, userId, from, to);

  return {
    target,
    weeks: weekStats(spans, days, target),
    days: trainingDays(days),
    milestones: milestones(days, today),
  };
}

/** The same ISO-week window as /api/stats/weeks: the current Berlin week and weeks - 1 before. */
export async function progressionFor(
  db: Readonly<D1Database>,
  userId: string,
  now: number,
  weeks: number,
  locale: Locale,
): Promise<ProgressionOverview> {
  const spans = weekWindow(berlinToday(now), weeks);
  const from = spans.at(0)?.week_start ?? "";
  const to = spans.at(-1)?.week_end ?? "";
  const sets = await strengthSetsInWindow(db, userId, from, to, locale);

  return { exercises: progressionOverview(sets) };
}
