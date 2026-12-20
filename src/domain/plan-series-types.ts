import type { DateString, Weekday } from "../types";

export type { Weekday } from "../types";

export type SeriesPlan = {
  readonly id: string;
  readonly planned_on: DateString;
  readonly origin_on: DateString;
  readonly origin_weekday: Weekday;
  readonly status: "planned" | "done" | "skipped";
  readonly updated_at: string;
  readonly started_at: string | null;
  readonly edited_at: string | null;
  readonly program_session: number | null;
  readonly exercise_ids: readonly string[];
  readonly title: string;
};

export type SeriesSourceView = {
  readonly kind: "routine" | "program";
  readonly id: string;
  readonly title: string;
};

export type SeriesChange =
  | { readonly kind: "weekdays"; readonly weekdays: readonly Weekday[] }
  | {
      readonly kind: "exercises";
      readonly plan_id: string;
      readonly exercise_ids: readonly string[];
    };

export type SeriesEntry = {
  readonly plan_id: string;
  readonly action: "move" | "edit" | "skip" | "keep";
  readonly reason:
    | "weekday_changed"
    | "exercise_changed"
    | "explicit"
    | "unchanged"
    | "today"
    | "past"
    | "started"
    | "edited"
    | "status";
  readonly from_on: DateString;
  readonly to_on: DateString;
  readonly from_weekday: Weekday;
  readonly to_weekday: Weekday;
  readonly title: string;
  readonly program_session: number | null;
};

export type SeriesConflict = {
  readonly plan_id: string;
  readonly reason: "target_occupied" | "duplicate_target";
  readonly target_on: DateString;
  readonly occupied_by: string | null;
};

export type SeriesCreate = {
  readonly planned_on: DateString;
  readonly origin_weekday: Weekday;
  readonly title: string;
  readonly program_session: number | null;
};

export type SeriesPreview = {
  readonly source: SeriesSourceView;
  readonly change: SeriesChange;
  readonly week_start: DateString | null;
  readonly skip_plan_ids: readonly string[];
  readonly revision: string;
  readonly today: DateString;
  readonly entries: readonly SeriesEntry[];
  readonly creates: readonly SeriesCreate[];
  readonly conflicts: readonly SeriesConflict[];
  readonly summary: {
    readonly move: number;
    readonly edit: number;
    readonly skip: number;
    readonly keep: number;
    readonly create: number;
    readonly conflicts: number;
  };
};

export type SeriesPreviewInput = {
  readonly today: DateString;
  readonly weekStart: DateString | null;
  readonly skipPlanIds: readonly string[];
  readonly source: SeriesSourceView;
  readonly change: SeriesChange;
  readonly oldWeekdays: readonly Weekday[];
  readonly plans: readonly SeriesPlan[];
  readonly handled: readonly DateString[];
  /** Number of A/B workouts in the run; 0 for a routine. */
  readonly workoutCount: number;
  /** Canonical key of the full request change; binds set values the id list does not show. */
  readonly scopeKey: string;
};

/** The weekday at the same position in the new list; the last one when the list got shorter. */
