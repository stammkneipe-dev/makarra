type PlanRef = { readonly id: string; readonly planned_on: string; readonly updated_at: string };

type PlanStatusRef = { readonly id: string; readonly status: string };

type PlanExerciseRef = {
  readonly id: string;
  readonly exercises: readonly { readonly exercise_id: string }[];
};

type PlanStartRef = { readonly id: string; readonly started_at: string | null };

type PlanSessionRef = { readonly program_session: number | null };

function first<T>(items: readonly T[], match: (item: T) => boolean): T | undefined {
  for (const item of items) if (match(item)) return item;

  return undefined;
}

export function planOn(plans: readonly PlanRef[], on: string): PlanRef | undefined {
  return first(plans, (plan) => plan.planned_on === on);
}

export function planById(plans: readonly PlanRef[], id: string | undefined): PlanRef | undefined {
  return first(plans, (plan) => plan.id === id);
}

export function statusById(
  plans: readonly PlanStatusRef[],
  id: string | undefined,
): string | undefined {
  return first(plans, (plan) => plan.id === id)?.status;
}

export function exerciseById(
  plans: readonly PlanExerciseRef[],
  id: string | undefined,
): string | undefined {
  return first(plans, (plan) => plan.id === id)?.exercises[0]?.exercise_id;
}

export function startedById(
  plans: readonly PlanStartRef[],
  id: string | undefined,
): string | null | undefined {
  return first(plans, (plan) => plan.id === id)?.started_at;
}

export function datesOf(plans: readonly { readonly planned_on: string }[]): string[] {
  const dates: string[] = [];

  for (const plan of plans) dates.push(plan.planned_on);

  return dates;
}

export function sessionsOf(plans: readonly PlanSessionRef[]): (number | null)[] {
  const sessions: (number | null)[] = [];

  for (const plan of plans) sessions.push(plan.program_session);

  return sessions;
}

export function uniqueDates(plans: readonly { readonly planned_on: string }[]): string[] {
  return [...new Set(datesOf(plans))].toSorted();
}

type EntryRef = {
  readonly plan_id: string;
  readonly from_on: string;
  readonly to_on: string;
  readonly action: string;
  readonly reason: string;
};

export function entryOf(
  entries: readonly EntryRef[],
  planId: string | undefined,
): EntryRef | undefined {
  return first(entries, (entry) => entry.plan_id === planId);
}

export function entryFrom(entries: readonly EntryRef[], on: string): EntryRef | undefined {
  return first(entries, (entry) => entry.from_on === on);
}

export function entryPairs(entries: readonly EntryRef[]): string[] {
  const pairs: string[] = [];

  for (const entry of entries) pairs.push(entry.from_on + "->" + entry.to_on + " " + entry.action);

  return pairs;
}
