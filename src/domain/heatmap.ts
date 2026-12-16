import type { DateString, TrainingDay } from "../types";
import type { DayCount } from "./weeks";

type Tally = {
  sessions: number;
  strength: number;
  bike: number;
  swim: number;
  minutes: number;
  distanceM: number;
};

const EMPTY_TALLY: Tally = { sessions: 0, strength: 0, bike: 0, swim: 0, minutes: 0, distanceM: 0 };

/** Four or more sessions on one day is the darkest cell; more would only flatten the scale. */
export function heatLevel(sessions: number): TrainingDay["level"] {
  if (sessions <= 0) return 0;

  if (sessions >= 4) return 4;

  if (sessions === 1) return 1;

  if (sessions === 2) return 2;

  return 3;
}

/**
 * The day counts grouped per date, oldest first, every session type together. A date with only a
 * warm-up session never reaches here: `sessionDayCounts` already dropped it.
 */
export function trainingDays(days: readonly DayCount[]): TrainingDay[] {
  const byDate = new Map<DateString, Tally>();

  for (const day of days) {
    const tally = byDate.get(day.performed_on) ?? { ...EMPTY_TALLY };

    tally.sessions += day.n;
    tally.minutes += day.minutes;
    tally.distanceM += day.distance_m;

    if (day.type === "strength") tally.strength += day.n;
    else if (day.type === "bike") tally.bike += day.n;
    else tally.swim += day.n;

    byDate.set(day.performed_on, tally);
  }

  return [...byDate.keys()]
    .toSorted((left, right) => (left < right ? -1 : left > right ? 1 : 0))
    .map((performed_on) => {
      const tally = byDate.get(performed_on) ?? EMPTY_TALLY;

      return {
        performed_on,
        sessions: tally.sessions,
        strength_sessions: tally.strength,
        bike_sessions: tally.bike,
        swim_sessions: tally.swim,
        minutes: tally.minutes,
        distance_m: tally.distanceM,
        level: heatLevel(tally.sessions),
      };
    });
}
