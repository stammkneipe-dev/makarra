export type DateString = string;

export type User = {
  id: string;
  email: string;
  created_at: string;
};

/** strength and cardio go into strength sessions and plans; bike is a session of its own (ADR-005). */
export type ExerciseKind = "strength" | "bike" | "cardio";

export type AttachableKind = "strength" | "cardio";

export type Exercise = {
  id: string;
  user_id: string | null;
  name: string;
  muscle_group: string;
  kind: ExerciseKind;
  video_url: string | null;
  /** German catalog name; null for custom exercises. */
  name_de: string | null;
  instructions: readonly string[];
  instructions_de: readonly string[];
  /** How-to images at https://images.makarra.stammkneipe.dev/<id>/<n>.jpg for n below this. */
  image_count: number;
  created_at: string;
  /** Empty for custom, cardio and bike exercises (ADR-011). */
  muscles: readonly ExerciseMuscle[];
};

/** A cardio set is one interval: duration_s is set, reps is 1 and weight_kg 0. Strength sets leave the interval fields null. */
export type SetEntry = {
  id: string;
  set_number: number;
  reps: number;
  weight_kg: number;
  duration_s: number | null;
  distance_m: number | null;
  level: number | null;
  /** True for a warm-up strength set; it sits in warmup_sets and no statistic reads it. */
  warmup: boolean;
};

export type SessionExercise = {
  id: string;
  exercise_id: string;
  exercise_name: string;
  exercise_name_de: string | null;
  position: number;
  notes: string | null;
  /** Warm-up strength sets; no statistic reads them. */
  warmup_sets: SetEntry[];
  /** Work sets only. */
  sets: SetEntry[];
};

type SessionBase = {
  id: string;
  client_request_id: string | null;
  performed_on: DateString;
  notes: string | null;
  created_at: string;
  updated_at: string;
};

export type StrengthSession = SessionBase & {
  type: "strength";
  exercises: SessionExercise[];
};

export type BikeSession = SessionBase & {
  type: "bike";
  duration_min: number;
  distance_km: number | null;
  kcal: number | null;
};

export type Session = StrengthSession | BikeSession;

export type Bodyweight = {
  id: string;
  measured_on: DateString;
  weight_kg: number;
  notes: string | null;
  created_at: string;
};

export type Profile = {
  display_name: string;
  height_cm: number | null;
  weekly_strength_target: number;
  latest_bodyweight: { measured_on: DateString; weight_kg: number } | null;
};

export type ApiTokenInfo = {
  id: string;
  name: string;
  created_at: string;
  last_used_at: string | null;
  revoked_at: string | null;
};

export type AuthConfig = { providers: { id: string; display_name: string }[] };

export type SetSnapshot = {
  weight_kg: number;
  reps: number;
  performed_on: DateString;
  session_id: string;
  set_number: number;
};

export type PersonalBest = {
  exercise_id: string;
  best_weight: SetSnapshot | null;
  best_reps: SetSnapshot | null;
  best_epley: (SetSnapshot & { epley_1rm: number }) | null;
};

export type Progression =
  | { kind: "no_history"; sets: 3; reps: 8 }
  | { kind: "add_weight"; weight_kg: number; reps: 8; sets: number }
  | { kind: "add_reps"; weight_kg: number; targets: { set_number: number; reps: number }[] }
  | { kind: "repeat"; sets: { set_number: number; reps: number; weight_kg: number }[] };

export type LiftSummary = { weight_kg: number; reps: number };

/** One strength exercise the user trained inside the window of GET /api/stats/progression. */
export type ExerciseProgress = {
  exercise_id: string;
  exercise_name: string;
  exercise_name_de: string | null;
  muscle_group: string;
  last_performed_on: DateString;
  /** Heaviest set of the latest session; on equal weight the one with more reps. */
  last_best: LiftSummary;
  /** Heaviest set of the earliest session in the window; null with only one session. */
  first_best_in_window: LiftSummary | null;
  sessions_in_window: number;
  suggestion: Progression;
};

export type ProgressionOverview = { exercises: ExerciseProgress[] };

export type WeekStat = {
  week_start: DateString;
  week_end: DateString;
  strength_sessions: number;
  bike_sessions: number;
  met_target: boolean;
};

export type WeeksResponse = { target: number; weeks: WeekStat[] };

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

export type HistoryEntry = {
  session_id: string;
  performed_on: DateString;
  warmup_sets: SetEntry[];
  sets: SetEntry[];
};

export type ExerciseHistory = { exercise: Exercise; entries: HistoryEntry[] };

export type Identity = { issuer: string; subject: string; email: string | null };

export type PlanStatus = "planned" | "done" | "skipped";

export type PlanSet = {
  id: string;
  set_number: number;
  reps: number;
  weight_kg: number | null;
  rest_seconds: number;
  duration_s: number | null;
  distance_m: number | null;
  level: number | null;
  warmup: boolean;
};

export type PlanExercise = {
  id: string;
  exercise_id: string;
  exercise_name: string;
  exercise_name_de: string | null;
  position: number;
  notes: string | null;
  warmup_sets: PlanSet[];
  /** Work sets only. */
  sets: PlanSet[];
};

export type Plan = {
  id: string;
  client_request_id: string | null;
  planned_on: DateString;
  title: string;
  notes: string | null;
  status: PlanStatus;
  session_id: string | null;
  exercises: PlanExercise[];
  created_at: string;
  updated_at: string;
  /** The program run that planned it (ADR Trainingspläne); null outside a program. */
  program_run_id: string | null;
  program_session: number | null;
};

export type AccountExport = {
  user: User;
  profile: Profile;
  identities: Identity[];
  exercises: Exercise[];
  sessions: Session[];
  bodyweight: Bodyweight[];
  plans: Plan[];
  templates: Template[];
};

/** ISO weekday: 1 is Monday, 7 is Sunday. */
export type Weekday = 1 | 2 | 3 | 4 | 5 | 6 | 7;

/** progressive: a routine plan takes each exercise's weight from its last session; fixed keeps the template's. */
export type TemplateWeights = "progressive" | "fixed";

export type TemplateSet = {
  id: string;
  set_number: number;
  reps: number;
  weight_kg: number | null;
  rest_seconds: number;
  /** Cardio target interval, like PlanSet; null on strength sets. */
  duration_s: number | null;
  distance_m: number | null;
  level: number | null;
  warmup: boolean;
};

export type TemplateExercise = {
  id: string;
  exercise_id: string;
  exercise_name: string;
  exercise_name_de: string | null;
  position: number;
  notes: string | null;
  warmup_sets: TemplateSet[];
  /** Work sets only. */
  sets: TemplateSet[];
};

/** A reusable workout. With weekdays it is a routine that plans itself for the next 7 days. */
export type Template = {
  id: string;
  client_request_id: string | null;
  title: string;
  notes: string | null;
  weekdays: readonly Weekday[];
  weights: TemplateWeights;
  paused: boolean;
  exercises: TemplateExercise[];
  created_at: string;
  updated_at: string;
};

export type ErrorCode = "unauthorized" | "validation" | "not_found" | "conflict" | "internal";

export type ErrorBody = {
  error: {
    code: ErrorCode;
    message: string;
    details?: {
      id?: string;
      reason?: string;
      issues?: { path: string; message: string }[];
    };
  };
};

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
