import { bodyweightBetween, findBodyweightOn } from "../db/bodyweight";
import { addDays, berlinToday } from "../domain/dates";
import { bodyweightTrend } from "../domain/trend";
import type { TrendResponse } from "../trend-types";
import type { ErrorBody } from "../types";

/** A rolling window of whole weeks that ends on Berlin today. */
export async function bodyweightTrendFor(
  db: Readonly<D1Database>,
  userId: string,
  now: number,
  weeks: number,
): Promise<TrendResponse> {
  const to = berlinToday(now);
  const from = addDays(to, 1 - 7 * weeks);

  return bodyweightTrend(from, to, await bodyweightBetween(db, userId, from, to));
}

/** The taken date answer; it names the row that already holds the date. */
export async function dateTaken(
  db: Readonly<D1Database>,
  measuredOn: string,
  userId: string,
): Promise<ErrorBody> {
  const existing = await findBodyweightOn(db, measuredOn, userId);
  const message = "A weigh-in already exists on that date.";
  const reason = "measured_on_taken";

  // The holder can be deleted between the refused write and this read.
  if (existing === undefined) return { error: { code: "conflict", message, details: { reason } } };

  return { error: { code: "conflict", message, details: { id: existing.id, reason } } };
}
