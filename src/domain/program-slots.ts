import type { DateString } from "../types";

export type OpenPlan = {
  readonly id: string;
  readonly planned_on: DateString;
  readonly program_session: number | null;
  /** Started or manually edited (ADR-042): the schedule keeps its day, number and exercises. */
  readonly protected?: boolean | undefined;
};

export type ProgramSchedule = {
  readonly create: readonly { readonly planned_on: DateString; readonly number: number }[];
  readonly renumber: readonly { readonly plan_id: string; readonly number: number }[];
  readonly drop: readonly string[];
};

export type Slot = {
  readonly planned_on: DateString;
  readonly plan_id: string | null;
  readonly protected: boolean;
};

export function reservedNumbers(slots: readonly Slot[], open: readonly OpenPlan[]): number[] {
  const reserved: number[] = [];

  for (const slot of slots)
    if (slot.protected && slot.plan_id !== null) {
      const plan = open.find((candidate) => candidate.id === slot.plan_id);
      const session = plan?.program_session;

      if (session !== null && session !== undefined) reserved.push(session);
    }

  return reserved;
}

export function assignSlots(
  slots: readonly Slot[],
  next: number | null,
  total: number,
  reserved: readonly number[],
): ProgramSchedule {
  const create: { planned_on: DateString; number: number }[] = [];
  const renumber: { plan_id: string; number: number }[] = [];
  const drop: string[] = [];

  let pointer = next ?? total + 1;

  for (const slot of slots) {
    if (slot.protected) continue;

    while (reserved.includes(pointer)) pointer += 1;

    const number = next === null ? total + 1 : pointer;

    pointer += 1;

    if (number > total) {
      if (slot.plan_id !== null) drop.push(slot.plan_id);
    } else if (slot.plan_id === null) create.push({ planned_on: slot.planned_on, number });
    else renumber.push({ plan_id: slot.plan_id, number });
  }

  return { create, renumber, drop };
}
