// Body measurement shapes (#287). src/types.ts is at its size limit, like trend-types.ts.

import type { DateString } from "./types";

/** The body parts a user can measure. New kinds are additive: old apps skip what they do not know. */
export const MEASUREMENT_KINDS = [
  "waist",
  "chest",
  "hips",
  "neck",
  "shoulders",
  "arm_left",
  "arm_right",
  "forearm_left",
  "forearm_right",
  "thigh_left",
  "thigh_right",
  "calf_left",
  "calf_right",
] as const;

export type MeasurementKind = (typeof MEASUREMENT_KINDS)[number];

export type Measurement = {
  id: string;
  measured_on: DateString;
  kind: MeasurementKind;
  value_cm: number;
  notes: string | null;
  created_at: string;
};

/** One point of a kind's trend; no created_at, which a chart never shows. */
export type MeasurementPoint = {
  id: string;
  measured_on: DateString;
  value_cm: number;
  notes: string | null;
};

export type MeasurementTrendResponse = {
  kind: MeasurementKind;
  from: DateString;
  to: DateString;
  points: MeasurementPoint[];
  latest: MeasurementPoint | null;
  delta_cm: number | null;
  window_delta_cm: number | null;
  slope_cm_per_week: number | null;
};
