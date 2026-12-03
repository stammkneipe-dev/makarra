// Bodyweight trend shapes; src/types.ts is at its size limit.

import type { DateString } from "./types";

export type TrendPoint = {
  id: string;
  measured_on: DateString;
  weight_kg: number;
  notes: string | null;
};

export type TrendResponse = {
  from: DateString;
  to: DateString;
  points: TrendPoint[];
  latest: TrendPoint | null;
  delta_kg: number | null;
  window_delta_kg: number | null;
  slope_kg_per_week: number | null;
};
