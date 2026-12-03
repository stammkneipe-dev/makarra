// Muscle volume and e1RM shapes (ADR-011); src/types.ts is at its size limit.

type DateString = string;

/** Muscle groups of the volume stats (ADR-011), in taxonomy order. */
export type Muscle =
  | "chest"
  | "back"
  | "shoulders"
  | "biceps"
  | "triceps"
  | "forearms"
  | "quads"
  | "hamstrings"
  | "glutes"
  | "calves"
  | "abs";

export type MuscleRole = "primary" | "secondary";

export type ExerciseMuscle = { readonly muscle: Muscle; readonly role: MuscleRole };

/** Best Epley estimate of one session: weight_kg * (1 + reps / 30) for reps 1..12 and weight above 0. */
export type E1rmEstimate = { e1rm_kg: number; set_number: number; reps: number; weight_kg: number };

export type MuscleWeekVolume = {
  muscle: Muscle;
  /** Fractional: a primary set counts 1, a secondary one 0.5. */
  sets: number;
  direct_sets: number;
  /** reps * weight_kg over direct sets only, whole kg. */
  tonnage_kg: number;
};

export type MuscleWeek = {
  week_start: DateString;
  week_end: DateString;
  muscles: MuscleWeekVolume[];
  unassigned_sets: number;
};

export type MuscleSummary = {
  muscle: Muscle;
  current_sets: number;
  average_sets: number | null;
  weeks_averaged: number;
};

export type MuscleVolume = { weeks: MuscleWeek[]; summary: MuscleSummary[] };
