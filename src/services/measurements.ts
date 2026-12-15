import { measurementsBetween, findMeasurementOn } from "../db/measurements";
import { addDays, berlinToday } from "../domain/dates";
import { measurementTrend } from "../domain/trend";
import type { MeasurementKind, MeasurementTrendResponse } from "../measurement-types";
import type { DateString, ErrorBody } from "../types";

/** A rolling window of whole weeks that ends on Berlin today, one kind at a time. */
export async function measurementTrendFor(
  db: Readonly<D1Database>,
  userId: string,
  now: number,
  kind: MeasurementKind,
  weeks: number,
): Promise<MeasurementTrendResponse> {
  const to = berlinToday(now);
  const from = addDays(to, 1 - 7 * weeks);

  return measurementTrend(kind, from, to, await measurementsBetween(db, userId, kind, from, to));
}

/** The taken answer; it names the row that already holds the date and kind. */
export async function measurementTaken(
  db: Readonly<D1Database>,
  measuredOn: DateString,
  kind: MeasurementKind,
  userId: string,
): Promise<ErrorBody> {
  const existing = await findMeasurementOn(db, measuredOn, kind, userId);
  const message = "A measurement of that kind already exists on that date.";
  const reason = "measured_on_taken";

  // The holder can be deleted between the refused write and this read.
  if (existing === undefined) return { error: { code: "conflict", message, details: { reason } } };

  return { error: { code: "conflict", message, details: { id: existing.id, reason } } };
}
