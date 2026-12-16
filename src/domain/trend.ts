import { daysBetween } from "./dates";
import type {
  MeasurementKind,
  MeasurementPoint,
  MeasurementTrendResponse,
} from "../measurement-types";
import type { TrendPoint, TrendResponse } from "../trend-types";
import type { DateString } from "../types";

type DaySample = { readonly day: number; readonly value: number };

/** One dated value; bodyweight and measurements differ only in the field name. */
type TrendSample = { readonly measured_on: DateString; readonly value: number };

function leastSquaresSlopePerDay(samples: readonly DaySample[]): number {
  let sumDay = 0;
  let sumValue = 0;

  for (const sample of samples) {
    sumDay += sample.day;
    sumValue += sample.value;
  }

  const meanDay = sumDay / samples.length;
  const meanValue = sumValue / samples.length;
  let covariance = 0;
  let variance = 0;

  for (const sample of samples) {
    const dayDeviation = sample.day - meanDay;

    covariance += dayDeviation * (sample.value - meanValue);
    variance += dayDeviation * dayDeviation;
  }

  return covariance / variance;
}

type TrendNumbers = {
  readonly delta: number | null;
  readonly windowDelta: number | null;
  readonly slopePerWeek: number | null;
};

/**
 * The numbers every trend shares. Points must be oldest first: delta is the last step and the
 * window delta the last minus the first. The slope needs two distinct dates.
 */
function trendNumbers(samples: readonly TrendSample[]): TrendNumbers {
  const latest = samples.at(-1) ?? null;
  const previous = samples.length > 1 ? (samples.at(-2) ?? null) : null;
  const oldest = samples.at(0) ?? null;

  const delta = previous === null || latest === null ? null : latest.value - previous.value;

  const windowDelta = latest === null || oldest === null ? null : latest.value - oldest.value;

  let slopePerWeek: number | null = null;
  const distinctDates = new Set(samples.map((sample) => sample.measured_on));

  if (oldest !== null && distinctDates.size >= 2) {
    const firstDate = oldest.measured_on;

    const daySamples: DaySample[] = samples.map((sample) => ({
      day: daysBetween(firstDate, sample.measured_on),
      value: sample.value,
    }));

    slopePerWeek = Math.round(leastSquaresSlopePerDay(daySamples) * 7 * 1000) / 1000;
  }

  return { delta, windowDelta, slopePerWeek };
}

export function bodyweightTrend(
  from: DateString,
  to: DateString,
  points: readonly Readonly<TrendPoint>[],
): TrendResponse {
  // Points must be the user's measurements oldest first; delta_kg depends on that order.
  const numbers = trendNumbers(points.map((point) => ({ ...point, value: point.weight_kg })));

  return {
    from,
    to,
    points: [...points],
    latest: points.at(-1) ?? null,
    delta_kg: numbers.delta,
    window_delta_kg: numbers.windowDelta,
    slope_kg_per_week: numbers.slopePerWeek,
  };
}

export function measurementTrend(
  kind: MeasurementKind,
  from: DateString,
  to: DateString,
  points: readonly Readonly<MeasurementPoint>[],
): MeasurementTrendResponse {
  // Points must be one kind's measurements oldest first; delta_cm depends on that order.
  const numbers = trendNumbers(points.map((point) => ({ ...point, value: point.value_cm })));

  return {
    kind,
    from,
    to,
    points: [...points],
    latest: points.at(-1) ?? null,
    delta_cm: numbers.delta,
    window_delta_cm: numbers.windowDelta,
    slope_cm_per_week: numbers.slopePerWeek,
  };
}
