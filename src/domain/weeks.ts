import type { DateString, WeekStat } from "../types";
import type { WeekSpan } from "./dates";
import { isoWeekStart } from "./dates";

/** How many sessions of one type the user logged on one date, with their minutes and meters. */
export type DayCount = {
  readonly performed_on: DateString;
  readonly type: "strength" | "bike" | "swim";
  readonly n: number;
  readonly minutes: number;
  readonly distance_m: number;
};

type Tally = { readonly sessions: number; readonly minutes: number; readonly distanceM: number };

const EMPTY: Tally = { sessions: 0, minutes: 0, distanceM: 0 };

/** Sums the days of one type per ISO week start. */
function tallies(days: readonly DayCount[], type: DayCount["type"]): Map<DateString, Tally> {
  const byWeek = new Map<DateString, Tally>();

  for (const day of days) {
    if (day.type !== type) continue;

    const weekStart = isoWeekStart(day.performed_on);
    const tally = byWeek.get(weekStart) ?? EMPTY;

    byWeek.set(weekStart, {
      sessions: tally.sessions + day.n,
      minutes: tally.minutes + day.minutes,
      distanceM: tally.distanceM + day.distance_m,
    });
  }

  return byWeek;
}

/** Only strength sessions count toward the target; rides and swims stand beside it. */
export function weekStats(
  spans: readonly WeekSpan[],
  days: readonly DayCount[],
  target: number,
): WeekStat[] {
  const strength = tallies(days, "strength");
  const bike = tallies(days, "bike");
  const swim = tallies(days, "swim");

  return spans.map((span) => {
    const strengthSessions = strength.get(span.week_start)?.sessions ?? 0;
    const swims = swim.get(span.week_start) ?? EMPTY;

    return {
      week_start: span.week_start,
      week_end: span.week_end,
      strength_sessions: strengthSessions,
      bike_sessions: bike.get(span.week_start)?.sessions ?? 0,
      swim_sessions: swims.sessions,
      swim_minutes: swims.minutes,
      swim_distance_m: swims.distanceM,
      met_target: strengthSessions >= target,
    };
  });
}
