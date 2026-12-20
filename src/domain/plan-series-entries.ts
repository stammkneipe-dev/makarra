import type { DateString, Weekday } from "../types";
import { addDays, isoWeekStart, isoWeekday } from "./dates";
import type { SeriesEntry, SeriesPlan } from "./plan-series-types";

export function entry(
  plan: Readonly<SeriesPlan>,
  action: SeriesEntry["action"],
  reason: SeriesEntry["reason"],
  toOn: DateString,
): SeriesEntry {
  return {
    plan_id: plan.id,
    action,
    reason,
    from_on: plan.planned_on,
    to_on: toOn,
    from_weekday: isoWeekday(plan.planned_on),
    to_weekday: isoWeekday(toOn),
    title: plan.title,
    program_session: plan.program_session,
  };
}

export function targetDate(plan: Readonly<SeriesPlan>, weekday: Weekday): DateString {
  return addDays(isoWeekStart(plan.planned_on), weekday - 1);
}
