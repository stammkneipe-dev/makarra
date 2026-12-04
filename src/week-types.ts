// Week stat shapes; src/types.ts re-exports them. Dates are YYYY-MM-DD.

/** Swims and rides stand beside the strength target; only strength_sessions meets it (ADR-017). */
export type WeekStat = {
  week_start: string;
  week_end: string;
  strength_sessions: number;
  bike_sessions: number;
  swim_sessions: number;
  swim_minutes: number;
  swim_distance_m: number;
  met_target: boolean;
};

export type WeeksResponse = { target: number; weeks: WeekStat[] };
