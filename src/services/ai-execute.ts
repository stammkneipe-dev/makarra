import { currentRun } from "../db/program-runs";
import { berlinToday } from "../domain/dates";
import type { ToolContext } from "../mcp/tool-kit";

import type { Action } from "./ai-schema";
import { appendNote, editTargets } from "../db/ai-edits";
import { patchRun } from "../db/program-run-patch";
import { startProgramRun } from "./program-runs";
import { planReadyWorkout } from "./ready-workouts";
import { confirmedWrite } from "../mcp/ai-writes";
import { coachTools } from "../mcp/ai-tools";

export async function execute(ctx: ToolContext, a: Action, run: string | null): Promise<boolean> {
  const { db, userId, clock, locale } = ctx;
  const today = berlinToday(clock());
  const nowIso = new Date(clock()).toISOString();

  switch (a.kind) {
    case "tool": {
      const spec = coachTools(ctx).get(a.name);

      if (!spec || spec.readOnly) return false;
      const result = await spec.call(a.input);

      return result !== null && result.isError !== true;
    }

    case "schedule":
    case "edit":
    case "delete":
      return confirmedWrite(ctx, a, run);
    case "start":
      return (
        await startProgramRun(
          db,
          { program_id: a.id, weekdays: a.weekdays, replace: run !== null },
          userId,
          clock,
          locale,
          run,
        )
      ).ok;
    case "ready":
      return (await planReadyWorkout(db, a.id, { planned_on: a.date }, userId, locale)).ok;
    case "note":
      return appendNote(db, userId, a.id, a.text, nowIso);

    case "days":
    case "progression":
    case "end":
    case "targets":
    case "swap":
      break;
  }

  return updateRun(ctx, a, run, today, nowIso);
}

async function updateRun(
  ctx: ToolContext,
  a: Action,
  run: string | null,
  today: string,
  nowIso: string,
): Promise<boolean> {
  const { db, userId, locale } = ctx;

  if (run === null) return false;

  if (a.kind === "swap" || a.kind === "targets") {
    const active = await currentRun(db, userId, today, locale);

    const old = active?.exercises.find(
      (item: { readonly exercise_id: string }) => item.exercise_id === a.id,
    );

    if (!old || active?.id !== run) return false;

    const edit =
      a.kind === "swap" ? { ...a, sets: old.sets, reps: old.reps } : { ...a, replacement: a.id };

    const changed = await editTargets(db, userId, run, active.workouts, edit);

    if (!changed) return false;
  }

  await patchRun(
    db,
    run,
    {
      weekdays: a.kind === "days" ? a.weekdays : undefined,
      progressive: a.kind === "progression" ? a.enabled : undefined,
      ended: a.kind === "end",
      dismissed: false,
      weights: [],
    },
    { userId, today, nowIso, locale },
  );

  return true;
}
