import type { DateString, WeekStat } from "../types";
import type { WeekSpan } from "./dates";
import { isoWeekStart } from "./dates";

/** How many sessions of one type the user logged on one date. */
export type DayCount = {
  readonly performed_on: DateString;
  readonly type: "strength" | "bike";
  readonly n: number;
};

export function weekStats(
  spans: readonly WeekSpan[],
  days: readonly DayCount[],
  target: number,
): WeekStat[] {
  const strength = new Map<DateString, number>();
  const bike = new Map<DateString, number>();

  for (const day of days) {
    const counts = day.type === "strength" ? strength : bike;
    const weekStart = isoWeekStart(day.performed_on);

    counts.set(weekStart, (counts.get(weekStart) ?? 0) + day.n);
  }

  return spans.map((span) => {
    const strengthSessions = strength.get(span.week_start) ?? 0;

    return {
      week_start: span.week_start,
      week_end: span.week_end,
      strength_sessions: strengthSessions,
      bike_sessions: bike.get(span.week_start) ?? 0,
      met_target: strengthSessions >= target,
    };
  });
}
