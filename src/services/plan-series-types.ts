import type { SeriesChange, SeriesPlan, SeriesPreview } from "../domain/plan-series";
import type { SeriesChangeBody } from "../plan-series-schemas";
import type { ErrorBody, Plan } from "../types";
import type { NewPlanExercise } from "../db/plans";
import type { SeriesSource } from "../db/plan-series";

export type SeriesPreviewView = Omit<SeriesPreview, "change"> & {
  readonly change: SeriesChangeBody;
};

export type SeriesFailure = {
  readonly ok: false;
  readonly status: 400 | 404 | 409;
  readonly body: ErrorBody;
};

export type SeriesPreviewResult =
  | { readonly ok: true; readonly preview: SeriesPreviewView }
  | SeriesFailure;

export type SeriesApplied = {
  readonly source: SeriesPreview["source"];
  readonly change: SeriesChangeBody;
  readonly revision: string;
  readonly moved: readonly {
    readonly plan_id: string;
    readonly from_on: string;
    readonly to_on: string;
  }[];
  readonly edited: readonly { readonly plan_id: string }[];
  readonly skipped: readonly { readonly plan_id: string }[];
  readonly kept: readonly { readonly plan_id: string; readonly reason: string }[];
  readonly created: readonly { readonly plan_id: string; readonly planned_on: string }[];
  readonly source_updated_at: string;
  readonly plans: readonly Plan[];
};

export type SeriesApplyResult =
  | { readonly ok: true; readonly applied: SeriesApplied }
  | SeriesFailure;

export type Prepared = {
  readonly source: SeriesSource;
  readonly plans: readonly SeriesPlan[];
  readonly preview: SeriesPreview;
  readonly preparedExercises: readonly Readonly<NewPlanExercise>[] | undefined;
  readonly change: SeriesChangeBody;
};

export type PreparedChange = {
  readonly change: SeriesChange;
  readonly preparedExercises: readonly Readonly<NewPlanExercise>[] | undefined;
};
