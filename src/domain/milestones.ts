import type { DateString, Milestone, MilestoneKind } from "../types";
import { addDays } from "./dates";
import type { DayCount } from "./weeks";

export const SESSION_STEPS = [10, 25, 50, 100, 250, 500, 1000] as const;
export const STREAK_STEPS = [3, 7, 14, 30, 100, 365] as const;

/** The days a streak has run: current counts back from today (or yesterday, before today's training), longest is the best run ever. */
export type Streaks = { readonly current: number; readonly longest: number };

function sessionsByDate(days: readonly DayCount[]): DateString[] {
  const dates = new Set<DateString>();

  for (const day of days) if (day.n > 0) dates.add(day.performed_on);

  return [...dates];
}

/** Consecutive training days ending at `end`, walking back one day at a time. */
function runEndingAt(dates: readonly DateString[], end: DateString): number {
  const trained = new Set(dates);
  let run = 0;
  let date = end;

  while (trained.has(date)) {
    run += 1;
    date = addDays(date, -1);
  }

  return run;
}

export function trainingStreaks(days: readonly DayCount[], today: DateString): Streaks {
  const dates = sessionsByDate(days);
  const yesterday = addDays(today, -1);

  // A streak stays alive through the day until it is trained: it only breaks after a full rest day.
  const current = dates.includes(today)
    ? runEndingAt(dates, today)
    : dates.includes(yesterday)
      ? runEndingAt(dates, yesterday)
      : 0;

  let longest = current;

  for (const date of dates) {
    // Only the end of a run can be its longest day: a date whose next day also trained starts nothing.
    if (!dates.includes(addDays(date, 1))) longest = Math.max(longest, runEndingAt(dates, date));
  }

  return { current, longest };
}

function steps(kind: MilestoneKind, thresholds: readonly number[], value: number): Milestone[] {
  return thresholds.map((threshold) => ({
    id: `${kind}-${String(threshold)}`,
    kind,
    threshold,
    value,
    achieved: value >= threshold,
  }));
}

/** Every step of both ladders, achieved or not; the UI shows the next one and the reached badges. */
export function milestones(days: readonly DayCount[], today: DateString): Milestone[] {
  const total = days.reduce((sum, day) => sum + day.n, 0);
  const streak = trainingStreaks(days, today);

  return [
    ...steps("sessions", SESSION_STEPS, total),
    ...steps("streak", STREAK_STEPS, streak.longest),
  ];
}
