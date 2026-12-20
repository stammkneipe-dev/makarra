import type { ExerciseEquipment, ExerciseMeasure } from "./exercise-types";
import type { DateString } from "./profile-types";

/** ISO weekday: 1 is Monday, 7 is Sunday. */
export type Weekday = 1 | 2 | 3 | 4 | 5 | 6 | 7;

/** progressive: a routine plan takes each exercise's weight from its last session; fixed keeps the template's. */
export type PlanStatus = "planned" | "done" | "skipped";

export type PlanSet = {
  readonly id: string;
  readonly set_number: number;
  readonly reps: number;
  readonly weight_kg: number | null;
  readonly rest_seconds: number;
  readonly duration_s: number | null;
  readonly distance_m: number | null;
  readonly level: number | null;
  readonly warmup: boolean;
};

export type PlanExercise = {
  readonly id: string;
  readonly exercise_id: string;
  readonly exercise_name: string;
  readonly exercise_name_de: string | null;
  /** The name in the request's language (Accept-Language, ADR-019); falls back like display_name. */
  readonly exercise_display_name: string;
  readonly exercise_measure: ExerciseMeasure;
  /** Equipment of the exercise (ADR-013 addendum). Barbell drives plate hints (ADR-029). */
  readonly exercise_equipment: ExerciseEquipment | null;
  readonly position: number;
  readonly notes: string | null;
  /** Same number as adjacent entries: one superset, in position order (ADR-012); null is none. */
  readonly superset: number | null;
  readonly warmup_sets: PlanSet[];
  /** Work sets only. */
  readonly sets: PlanSet[];
};

/** Where a plan came from (ADR-042); origin_on stays the series slot when planned_on moves. */
export type PlanOrigin = {
  readonly origin_on: DateString;
  readonly origin_weekday: Weekday;
  readonly moved: boolean;
} & (
  | { readonly kind: "manual" }
  | { readonly kind: "routine"; readonly template_id: string }
  | { readonly kind: "program"; readonly program_run_id: string }
);

export type Plan = {
  readonly created_by_user_id?: string;
  readonly created_by_name?: string | null;
  readonly id: string;
  readonly client_request_id: string | null;
  readonly planned_on: DateString;
  readonly title: string;
  readonly notes: string | null;
  readonly status: PlanStatus;
  readonly session_id: string | null;
  readonly exercises: PlanExercise[];
  readonly created_at: string;
  readonly updated_at: string;
  /** The program run that planned it (ADR Trainingspläne); null outside a program. */
  readonly program_run_id: string | null;
  readonly program_session: number | null;
  readonly origin: PlanOrigin;
  /** Start lock (ADR-042): set by start, cleared by cancel; a started unit refuses edits. */
  readonly started_at: string | null;
  readonly cancelled_at: string | null;
  /** Moved or exercise-edited; series alignment keeps it. */
  readonly edited_at: string | null;
};
