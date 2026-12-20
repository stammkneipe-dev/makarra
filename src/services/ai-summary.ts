import { currentRun } from "../db/program-runs";
import { berlinToday } from "../domain/dates";
import type { ToolContext } from "../mcp/tool-kit";

import type { Action } from "./ai-schema";
import { findProgram } from "../db/programs";
import { findReadyWorkout } from "../db/ready-workouts";
import { findSession } from "../db/sessions";
import { findPlan } from "../db/plans";
import { schedule, replacement } from "./ai-schedule";
import {
  calendarDate,
  cardExercise,
  scopeLabel,
  sessionName,
  trainingDays,
  weekly,
} from "./ai-card-copy";

/** Summary and run revision of a plan action; generic tool actions go through ai-titles. */
export async function describe(
  ctx: ToolContext,
  a: Exclude<Action, { kind: "tool" }>,
): Promise<{ summary: string; run: string | null } | null> {
  if (a.kind === "edit") return replacement(ctx, a);

  if (a.kind === "schedule") {
    const draft = await schedule(ctx, a);

    return draft ? { run: null, summary: draft.summary } : null;
  }

  if (a.kind !== "start" && a.kind !== "ready" && a.kind !== "note" && a.kind !== "delete")
    return describeRun(ctx, a);

  return describeTarget(ctx, a);
}

async function describeTarget(
  ctx: ToolContext,
  a: Extract<Action, { kind: "start" | "ready" | "note" | "delete" }>,
) {
  const { db, userId, locale } = ctx;
  const current = await currentRun(db, userId, berlinToday(ctx.clock()), locale);
  const active = current?.status === "active" ? current : null;
  const run = active?.id ?? null;

  switch (a.kind) {
    case "start": {
      const program = await findProgram(db, a.id, userId, locale);

      if (!program) return null;
      const prefix = active ? `${active.title} → ` : "";

      return {
        run,
        summary: `${prefix}${program.display_title} · ${weekly(program.sessions_per_week, locale)}\n${trainingDays(a.weekdays, locale)}`,
      };
    }

    case "ready": {
      const workout = await findReadyWorkout(db, a.id, locale);

      return workout
        ? { run, summary: `${workout.display_title} · ${calendarDate(a.date, locale)}` }
        : null;
    }

    case "note": {
      const session = await findSession(db, a.id, userId, locale);

      if (!session) return null;
      const date = calendarDate(session.performed_on, locale);

      return { run, summary: `${date} · ${sessionName(session.type, locale)}: ${a.text}` };
    }

    case "delete":
      break;
  }

  const plan = await findPlan(db, a.id, userId, locale);

  return plan?.status === "planned"
    ? { run, summary: `${plan.title} · ${calendarDate(plan.planned_on, locale)}` }
    : null;
}

async function describeRun(
  ctx: ToolContext,
  a: Extract<Action, { kind: "days" | "progression" | "end" | "targets" | "swap" }>,
) {
  const { db, userId, locale } = ctx;
  const active = await currentRun(db, userId, berlinToday(ctx.clock()), locale);

  if (active?.status !== "active") return null;
  const run = active.id;

  if (a.kind === "end") return { run, summary: active.title };

  if (a.kind === "days")
    return {
      run,
      summary: `${active.title} · ${trainingDays(active.weekdays, locale)} → ${trainingDays(a.weekdays, locale)} · ${scopeLabel("permanent", locale)}`,
    };

  if (a.kind === "progression")
    return { run, summary: `${active.title} · ${a.enabled ? "✓" : "✗"}` };

  const old = active.exercises.find(
    (item: { readonly exercise_id: string }) => item.exercise_id === a.id,
  );

  if (!old || old.duration_s !== null) return null;

  if (a.kind === "targets")
    return { run, summary: `${old.exercise_display_name} · ${a.sets} × ${a.reps}` };
  const next = await cardExercise(ctx, a.replacement);

  if (
    next?.kind !== "strength" ||
    next.measure !== "reps" ||
    active.exercises.some(
      (item: { readonly exercise_id: string }) => item.exercise_id === a.replacement,
    )
  )
    return null;

  return { run, summary: `${old.exercise_display_name} → ${next.display_name}` };
}
