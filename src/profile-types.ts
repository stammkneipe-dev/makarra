import type { LimitedJoint } from "./joint-types";

/** A calendar date `YYYY-MM-DD`. */
export type DateString = string;

/** A fixed palette key for one plate's color (ADR-029); unknown keys read as the standard color. */
export type PlateColorKey =
  | "red"
  | "blue"
  | "yellow"
  | "green"
  | "white"
  | "black"
  | "silver"
  | "orange"
  | "purple";

export type Profile = {
  display_name: string;
  height_cm: number | null;
  weekly_strength_target: number;
  bar_weight_kg: number;
  enabled_plates_kg: readonly number[];
  /** Color overrides by plate kg as string ("25", "2.5"); absent keys use the standard color. */
  plate_colors: Readonly<Partial<Record<string, PlateColorKey>>>;
  /** Joints or body areas the user marked as limited (issue #438); new plans avoid loading them. */
  limited_joints: readonly LimitedJoint[];
  latest_bodyweight: { measured_on: DateString; weight_kg: number } | null;
};

export type Identity = { issuer: string; subject: string; email: string | null };

export type Bodyweight = {
  id: string;
  measured_on: DateString;
  weight_kg: number;
  notes: string | null;
  created_at: string;
};

export type * from "./gym-types";
