import type { SeriesPlan, SeriesPreview } from "./plan-series-types";

type RevisionPlan = {
  readonly id: string;
  readonly on: string;
  readonly origin: string;
  readonly status: string;
  readonly updated: string;
  readonly started: string | null;
  readonly edited: string | null;
  readonly session: number | null;
  readonly exercises: readonly string[];
};

function revisionPlan(plan: Readonly<SeriesPlan>): RevisionPlan {
  return {
    id: plan.id,
    on: plan.planned_on,
    origin: plan.origin_on,
    status: plan.status,
    updated: plan.updated_at,
    started: plan.started_at,
    edited: plan.edited_at,
    session: plan.program_session,
    exercises: plan.exercise_ids,
  };
}

/** Opaque stable revision over everything an apply must still match. */
export function seriesRevision(
  preview: Readonly<Omit<SeriesPreview, "revision" | "summary" | "conflicts" | "creates">>,
  plans: readonly SeriesPlan[],
  scopeKey: string,
): string {
  const canonical = JSON.stringify({
    source: preview.source,
    change: preview.change,
    week_start: preview.week_start,
    skip: [...preview.skip_plan_ids].toSorted(),
    scope: scopeKey,
    today: preview.today,
    entries: preview.entries.map((item) => ({
      id: item.plan_id,
      action: item.action,
      to: item.to_on,
    })),
    plans: plans
      .map((plan) => revisionPlan(plan))
      .toSorted((left, right) => left.id.localeCompare(right.id)),
  });

  let hash = 0xcbf29ce484222325n;

  for (let index = 0; index < canonical.length; index += 1) {
    hash ^= BigInt(canonical.codePointAt(index) ?? 0);
    hash = BigInt.asUintN(64, hash * 0x100000001b3n);
  }

  return hash.toString(16).padStart(16, "0");
}
