import { daysBetween } from "./dates";
import type { TrendPoint, TrendResponse } from "../trend-types";
import type { DateString } from "../types";

type DaySample = { readonly day: number; readonly weight: number };

function leastSquaresSlopePerDay(samples: readonly DaySample[]): number {
  let sumDay = 0;
  let sumWeight = 0;

  for (const sample of samples) {
    sumDay += sample.day;
    sumWeight += sample.weight;
  }

  const meanDay = sumDay / samples.length;
  const meanWeight = sumWeight / samples.length;
  let covariance = 0;
  let variance = 0;

  for (const sample of samples) {
    const dayDeviation = sample.day - meanDay;

    covariance += dayDeviation * (sample.weight - meanWeight);
    variance += dayDeviation * dayDeviation;
  }

  return covariance / variance;
}

export function bodyweightTrend(
  from: DateString,
  to: DateString,
  points: readonly Readonly<TrendPoint>[],
): TrendResponse {
  // Points must be the user's measurements oldest first; delta_kg depends on that order.
  const latest = points.at(-1) ?? null;
  const previous = points.length > 1 ? (points.at(-2) ?? null) : null;
  const oldest = points.at(0) ?? null;

  const deltaKg =
    previous === null || latest === null ? null : latest.weight_kg - previous.weight_kg;

  const windowDeltaKg =
    latest === null || oldest === null ? null : latest.weight_kg - oldest.weight_kg;

  let slopeKgPerWeek: number | null = null;
  const distinctDates = new Set(points.map((point) => point.measured_on));

  if (oldest !== null && distinctDates.size >= 2) {
    const firstDate = oldest.measured_on;

    const samples: DaySample[] = points.map((point) => ({
      day: daysBetween(firstDate, point.measured_on),
      weight: point.weight_kg,
    }));

    slopeKgPerWeek = Math.round(leastSquaresSlopePerDay(samples) * 7 * 1000) / 1000;
  }

  return {
    from,
    to,
    points: [...points],
    latest,
    delta_kg: deltaKg,
    window_delta_kg: windowDeltaKg,
    slope_kg_per_week: slopeKgPerWeek,
  };
}
