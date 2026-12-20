import { addDays, isoWeekStart, isoWeekday } from "./dates";
import { seriesRevision } from "./plan-series-revision";
import type { DateString, Weekday } from "../types";
import type {
  SeriesConflict,
  SeriesCreate,
  SeriesEntry,
  SeriesPlan,
  SeriesPreview,
  SeriesPreviewInput,
} from "./plan-series-types";

export type * from "./plan-series-types";

export { seriesRevision } from "./plan-series-revision";

/** A plan as the series logic sees it; the DB module fills it (ADR-042). */
export function weekdayTarget(
  originWeekday: Weekday,
  oldWeekdays: readonly Weekday[],
  newWeekdays: readonly Weekday[],
): Weekday {
  const index = oldWeekdays.indexOf(originWeekday);

  if (index === -1 || newWeekdays.length === 0) return originWeekday;

  return newWeekdays[Math.min(index, newWeekdays.length - 1)] ?? originWeekday;
}

function workoutIndex(session: number, workoutCount: number): number {
  return workoutCount < 1 ? 0 : (session - 1) % workoutCount;
}

/** Program exercise changes only touch plans of the same A/B position. */
function sameWorkoutPosition(
  plan: Readonly<SeriesPlan>,
  sourcePlan: Readonly<SeriesPlan> | undefined,
  workoutCount: number,
): boolean {
  if (sourcePlan === undefined) return false;

  if (sourcePlan.program_session === null || plan.program_session === null)
    return plan.exercise_ids.join(",") === sourcePlan.exercise_ids.join(",");

  return (
    workoutIndex(plan.program_session, workoutCount) ===
    workoutIndex(sourcePlan.program_session, workoutCount)
  );
}

function inScope(plan: Readonly<SeriesPlan>, weekStart: DateString | null): boolean {
  if (weekStart === null) return true;

  return plan.planned_on >= weekStart && plan.planned_on <= addDays(weekStart, 6);
}

function keepReason(
  plan: Readonly<SeriesPlan>,
  today: DateString,
  weekStart: DateString | null,
): SeriesEntry["reason"] | undefined {
  if (plan.status !== "planned") return "status";

  if (plan.started_at !== null) return "started";

  if (plan.edited_at !== null) return "edited";

  if (plan.planned_on < today) return "past";

  if (weekStart === null && plan.planned_on === today) return "today";

  return undefined;
}

function entry(
  plan: Readonly<SeriesPlan>,
  action: SeriesEntry["action"],
  reason: SeriesEntry["reason"],
  toOn: DateString,
): SeriesEntry {
  return {
    plan_id: plan.id,
    action,
    reason,
    from_on: plan.planned_on,
    to_on: toOn,
    from_weekday: isoWeekday(plan.planned_on),
    to_weekday: isoWeekday(toOn),
    title: plan.title,
    program_session: plan.program_session,
  };
}

function targetDate(plan: Readonly<SeriesPlan>, weekday: Weekday): DateString {
  return addDays(isoWeekStart(plan.planned_on), weekday - 1);
}

function weekdayEntries(
  input: Readonly<SeriesPreviewInput> & {
    readonly change: { readonly kind: "weekdays"; readonly weekdays: readonly Weekday[] };
  },
  floor: DateString,
): SeriesEntry[] {
  const entries: SeriesEntry[] = [];

  for (const plan of input.plans) {
    if (!inScope(plan, input.weekStart)) continue;

    const kept = keepReason(plan, input.today, input.weekStart);

    if (kept !== undefined) {
      entries.push(entry(plan, "keep", kept, plan.planned_on));
      continue;
    }

    if (input.skipPlanIds.includes(plan.id)) {
      entries.push(entry(plan, "skip", "explicit", plan.planned_on));
      continue;
    }

    const target = targetDate(
      plan,
      weekdayTarget(plan.origin_weekday, input.oldWeekdays, input.change.weekdays),
    );

    if (target < floor) {
      const occupied = input.plans.some(
        (other) =>
          other.id !== plan.id && other.planned_on === target && other.status === "planned",
      );

      entries.push(
        occupied
          ? entry(plan, "move", "weekday_changed", target)
          : entry(plan, "keep", target < input.today ? "past" : "today", plan.planned_on),
      );
    } else if (target === plan.planned_on) entries.push(entry(plan, "keep", "unchanged", target));
    else entries.push(entry(plan, "move", "weekday_changed", target));
  }

  return entries;
}

function exerciseEntries(
  input: Readonly<SeriesPreviewInput> & {
    readonly change: { readonly kind: "exercises"; readonly plan_id: string };
  },
): SeriesEntry[] {
  const sourcePlan = input.plans.find((plan) => plan.id === input.change.plan_id);
  const entries: SeriesEntry[] = [];

  for (const plan of input.plans) {
    if (!inScope(plan, input.weekStart)) continue;

    const kept = keepReason(plan, input.today, input.weekStart);

    if (kept !== undefined) {
      entries.push(entry(plan, "keep", kept, plan.planned_on));
      continue;
    }

    if (input.skipPlanIds.includes(plan.id)) {
      entries.push(entry(plan, "skip", "explicit", plan.planned_on));
      continue;
    }

    const matches =
      plan.id !== input.change.plan_id &&
      (input.source.kind === "routine" ||
        sameWorkoutPosition(plan, sourcePlan, input.workoutCount));

    entries.push(
      matches
        ? entry(plan, "edit", "exercise_changed", plan.planned_on)
        : entry(plan, "keep", "unchanged", plan.planned_on),
    );
  }

  return entries;
}

function conflicts(entries: readonly SeriesEntry[]): SeriesConflict[] {
  const byDate = new Map<string, SeriesEntry[]>();

  for (const current of entries) {
    if (current.action === "skip") continue;

    const on =
      current.action === "move" || current.action === "edit" ? current.to_on : current.from_on;

    const list = byDate.get(on) ?? [];

    list.push(current);
    byDate.set(on, list);
  }

  const found: SeriesConflict[] = [];

  for (const [on, list] of byDate) {
    if (list.length < 2) continue;

    const movers = list.filter((item) => item.action === "move" || item.action === "edit");

    for (const mover of movers) {
      const other = list.find((item) => item.plan_id !== mover.plan_id);
      const alsoMoving = other?.action === "move" || other?.action === "edit";

      found.push({
        plan_id: mover.plan_id,
        reason: alsoMoving ? "duplicate_target" : "target_occupied",
        target_on: on,
        occupied_by: other?.plan_id ?? null,
      });
    }
  }

  return found;
}

function creates(
  input: Readonly<SeriesPreviewInput> & {
    readonly change: { readonly kind: "weekdays"; readonly weekdays: readonly Weekday[] };
  },
  entries: readonly SeriesEntry[],
): SeriesCreate[] {
  // A week-scoped change moves and skips existing units; it never adds one.
  if (input.weekStart !== null) return [];

  const taken = new Set<string>();

  for (const current of entries) {
    if (current.action === "move" || current.action === "edit" || current.action === "keep")
      taken.add(current.to_on);
  }

  for (const day of input.handled) taken.add(day);

  const from = input.weekStart ?? input.today;
  const to = input.weekStart === null ? addDays(input.today, 6) : addDays(input.weekStart, 6);
  const created: SeriesCreate[] = [];

  for (let day = from; day <= to; day = addDays(day, 1)) {
    if (day < input.today || !input.change.weekdays.includes(isoWeekday(day)) || taken.has(day))
      continue;

    created.push({
      planned_on: day,
      origin_weekday: isoWeekday(day),
      title: input.source.title,
      program_session: null,
    });
  }

  return created;
}

export function planSeriesPreview(input: Readonly<SeriesPreviewInput>): SeriesPreview {
  // A permanent change never targets today (it could duplicate it); a week change may.
  const floor =
    input.weekStart === null
      ? addDays(input.today, 1)
      : input.weekStart > input.today
        ? input.weekStart
        : input.today;

  const entries =
    input.change.kind === "weekdays"
      ? weekdayEntries({ ...input, change: input.change }, floor)
      : exerciseEntries({ ...input, change: input.change });

  const found = conflicts(entries);

  const created =
    input.change.kind === "weekdays" ? creates({ ...input, change: input.change }, entries) : [];

  const base = {
    source: input.source,
    change: input.change,
    week_start: input.weekStart,
    skip_plan_ids: input.skipPlanIds,
    today: input.today,
    entries,
    creates: created,
    conflicts: found,
  };

  return {
    ...base,
    revision: seriesRevision(base, input.plans, input.scopeKey),
    summary: {
      move: entries.filter((item) => item.action === "move").length,
      edit: entries.filter((item) => item.action === "edit").length,
      skip: entries.filter((item) => item.action === "skip").length,
      keep: entries.filter((item) => item.action === "keep").length,
      create: created.length,
      conflicts: found.length,
    },
  };
}
