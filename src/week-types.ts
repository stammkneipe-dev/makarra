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

/** One day with training, aggregated over its sessions; the heatmap colours it by `level`. */
export type TrainingDay = {
  performed_on: string;
  sessions: number;
  strength_sessions: number;
  bike_sessions: number;
  swim_sessions: number;
  minutes: number;
  distance_m: number;
  /** 0 rest, 1..3 that many sessions, 4 four or more; the shared intensity rule of both apps. */
  level: 0 | 1 | 2 | 3 | 4;
};

/** What a milestone counts: logged sessions in total, or consecutive training days. */
export type MilestoneKind = "sessions" | "streak";

export type Milestone = {
  /** Stable across responses: "sessions-100", "streak-7". */
  id: string;
  kind: MilestoneKind;
  threshold: number;
  /** The user's total sessions or longest streak; the same for every step of one kind. */
  value: number;
  achieved: boolean;
};

/**
 * The week window's days with training and the milestone ladders, additive fields a client from
 * before them ignores (ADR-009). Both cover the same window as `weeks`.
 */
export type WeeksResponse = {
  target: number;
  weeks: WeekStat[];
  days: TrainingDay[];
  milestones: Milestone[];
};
