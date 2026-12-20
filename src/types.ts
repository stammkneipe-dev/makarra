import type {
  ExerciseEquipment,
  ExerciseMeasure,
  ExerciseSettings,
  LocalizedExercise,
} from "./exercise-types";
import type { E1rmEstimate } from "./muscle-types";
import type { Bodyweight, DateString, Identity, Profile } from "./profile-types";

export type * from "./exercise-types";

export type * from "./week-types";

export type * from "./entitlement-types";

export type * from "./code-types";

export type * from "./error-types";

export type * from "./profile-types";

export type User = {
  id: string;
  email: string;
  created_at: string;
};

/** How a work set was performed (#288); new values may appear, read unknown as normal. */
export type SetType = "normal" | "drop" | "failure" | "rest_pause";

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
  /** Set type of the work; `normal` for every set an old app logs. */
  set_type: SetType;
  /** Rate of perceived exertion, 1 to 10 in half steps; null when not recorded. */
  rpe: number | null;
  /** Reps in reserve, 0 to 10; null when not recorded. */
  rir: number | null;
};

export type SessionExercise = {
  id: string;
  exercise_id: string;
  exercise_name: string;
  exercise_name_de: string | null;
  /** The name in the request's language (Accept-Language, ADR-019); falls back like display_name. */
  exercise_display_name: string;
  exercise_measure: ExerciseMeasure;
  /** Equipment of the exercise (ADR-013 addendum). Barbell drives plate hints (ADR-029). */
  exercise_equipment: ExerciseEquipment | null;
  position: number;
  notes: string | null;
  /** Same number as adjacent entries: one superset, in position order (ADR-012); null is none. */
  superset: number | null;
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

/** distance_m in whole meters; pool_length_m is the lap length, null in open water (ADR-017). */
export type SwimSession = SessionBase & {
  type: "swim";
  duration_min: number;
  distance_m: number | null;
  pool_length_m: number | null;
  kcal: number | null;
};

export type Session = StrengthSession | BikeSession | SwimSession;

/**
 * `talos` keys (`stk_`, one year) live in Ory Talos and their id is the Talos key id; `legacy`
 * tokens (`ft_`, no expiry) live in D1 and their id is the stored hash.
 */
export type ApiTokenKind = "talos" | "legacy";

export type ApiTokenInfo = {
  id: string;
  name: string;
  created_at: string;
  last_used_at: string | null;
  revoked_at: string | null;
  kind: ApiTokenKind;
  expires_at: string | null;
};

export type AuthConfig = { providers: { id: string; display_name: string }[] };

/** duration_s is the time held on a time set (issue #93); null on a rep set. */
export type SetSnapshot = {
  weight_kg: number;
  reps: number;
  duration_s: number | null;
  performed_on: DateString;
  session_id: string;
  set_number: number;
};

export type PersonalBest = {
  exercise_id: string;
  best_weight: SetSnapshot | null;
  best_reps: SetSnapshot | null;
  best_epley: (SetSnapshot & { epley_1rm: number }) | null;
  /** Longest time set, heavier on a tie; null on a rep exercise. */
  best_duration: SetSnapshot | null;
};

/** On a time exercise a repeat set carries duration_s: the next target, 5 s above the last. */
export type RepeatSet = {
  set_number: number;
  reps: number;
  weight_kg: number;
  duration_s?: number;
};

export type Progression =
  | { kind: "no_history"; sets: 3; reps: 8 }
  | { kind: "add_weight"; weight_kg: number; reps: 8; sets: number }
  | { kind: "add_reps"; weight_kg: number; targets: { set_number: number; reps: number }[] }
  | { kind: "repeat"; sets: RepeatSet[] };

/** duration_s is set on a time exercise: the longest hold, not the heaviest set. */
export type LiftSummary = { weight_kg: number; reps: number; duration_s: number | null };

/** One strength exercise the user trained inside the window of GET /api/stats/progression. */
export type ExerciseProgress = {
  exercise_id: string;
  exercise_name: string;
  exercise_name_de: string | null;
  /** The name in the request's language (Accept-Language, ADR-019); falls back like display_name. */
  exercise_display_name: string;
  muscle_group: string;
  last_performed_on: DateString;
  /** Heaviest set of the latest session, more reps on a tie; on a time exercise the longest hold. */
  last_best: LiftSummary;
  /** Same pick in the earliest session in the window; null with only one session. */
  first_best_in_window: LiftSummary | null;
  sessions_in_window: number;
  suggestion: Progression;
  /** Best Epley estimate of the latest session; null without an estimable set. */
  last_e1rm_kg: number | null;
};

export type ProgressionOverview = { exercises: ExerciseProgress[] };

export type HistoryEntry = {
  session_id: string;
  performed_on: DateString;
  warmup_sets: SetEntry[];
  sets: SetEntry[];
  e1rm: E1rmEstimate | null;
};

export type ExerciseHistory = { exercise: LocalizedExercise; entries: HistoryEntry[] };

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
  /** The name in the request's language (Accept-Language, ADR-019); falls back like display_name. */
  exercise_display_name: string;
  exercise_measure: ExerciseMeasure;
  /** Equipment of the exercise (ADR-013 addendum). Barbell drives plate hints (ADR-029). */
  exercise_equipment: ExerciseEquipment | null;
  position: number;
  notes: string | null;
  /** Same number as adjacent entries: one superset, in position order (ADR-012); null is none. */
  superset: number | null;
  warmup_sets: PlanSet[];
  /** Work sets only. */
  sets: PlanSet[];
};

/** Where a plan came from (ADR-042); origin_on stays the series slot when planned_on moves. */
export type PlanOrigin =
  | {
      kind: "manual";
      origin_on: DateString;
      origin_weekday: Weekday;
      moved: boolean;
    }
  | {
      kind: "routine";
      template_id: string;
      origin_on: DateString;
      origin_weekday: Weekday;
      moved: boolean;
    }
  | {
      kind: "program";
      program_run_id: string;
      origin_on: DateString;
      origin_weekday: Weekday;
      moved: boolean;
    };

export type Plan = {
  created_by_user_id?: string;
  created_by_name?: string | null;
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
  origin: PlanOrigin;
  /** Set by POST /api/plans/{id}/start; a started unit is protected from move, edit and delete. */
  started_at: string | null;
  /** Set by POST /api/plans/{id}/cancel; informational. */
  cancelled_at: string | null;
  /** A moved or exercise-edited plan; series alignment keeps it. */
  edited_at: string | null;
};

export type AccountExport = {
  user: User;
  profile: Profile;
  identities: Identity[];
  exercises: LocalizedExercise[];
  sessions: Session[];
  bodyweight: Bodyweight[];
  plans: Plan[];
  templates: Template[];
  /** Machine settings per exercise (#94), catalog and own; exercises without any are left out. */
  exercise_settings: ExerciseSettings[];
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
  /** The name in the request's language (Accept-Language, ADR-019); falls back like display_name. */
  exercise_display_name: string;
  exercise_measure: ExerciseMeasure;
  position: number;
  notes: string | null;
  /** Same number as adjacent entries: one superset, in position order (ADR-012); null is none. */
  superset: number | null;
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
