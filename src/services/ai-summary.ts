import { currentRun } from "../db/program-runs";
import { berlinToday } from "../domain/dates";
import type { ToolContext } from "../mcp/tool-kit";

import {
  planIdInput,
  planPatchInput,
  seriesApplyInput,
  type Action,
  type ToolArguments,
} from "./ai-schema";
import { findProgram } from "../db/programs";
import { findReadyWorkout } from "../db/ready-workouts";
import { findSession } from "../db/sessions";
import { findPlan } from "../db/plans";
import { schedule, replacement, seriesPreview } from "./ai-schedule";
import {
  calendarDate,
  cardExercise,
  exerciseLines,
  notesLabel,
  scopeLabel,
  seriesSummary,
  sessionName,
  startedLabel,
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

type ToolDetails = { readonly summary: string; readonly run: string | null };

/** The patch card: date, title and notes changes plus every proposed exercise. */
async function patchDetails(ctx: ToolContext, args: ToolArguments): Promise<ToolDetails | null> {
  const parsed = planPatchInput.safeParse(args);

  if (!parsed.success) return null;

  const plan = await findPlan(ctx.db, parsed.data.id, ctx.userId, ctx.locale);

  if (plan === undefined || plan.started_at !== null) return null;

  const expected = parsed.data.expected_updated_at;

  if (expected !== undefined && expected !== plan.updated_at) return null;

  const target = parsed.data.planned_on;

  const date =
    target === undefined || target === plan.planned_on
      ? calendarDate(plan.planned_on, ctx.locale)
      : `${calendarDate(plan.planned_on, ctx.locale)} → ${calendarDate(target, ctx.locale)}`;

  const title =
    parsed.data.title === undefined || parsed.data.title === plan.title
      ? plan.title
      : `${plan.title} → ${parsed.data.title}`;

  const lines = [`${scopeLabel("unit", ctx.locale)} · ${title} · ${date}`];

  if (parsed.data.notes !== undefined)
    lines.push(`${notesLabel(ctx.locale)}: ${parsed.data.notes ?? "–"}`);

  if (parsed.data.exercises !== undefined) {
    const exercises = await exerciseLines(ctx, parsed.data.exercises);

    if (exercises === null) return null;
    lines.push(...exercises);
  }

  return { run: plan.updated_at, summary: lines.join("\n") };
}

/** Start and cancel cards: only the server's started_at may call a unit started. */
async function unitDetails(
  ctx: ToolContext,
  name: string,
  args: ToolArguments,
): Promise<ToolDetails | null | undefined> {
  if (name === "patch_plan") return patchDetails(ctx, args);

  if (name !== "start_plan" && name !== "cancel_plan") return undefined;

  const parsed = planIdInput.safeParse(args);

  if (!parsed.success) return null;

  const plan = await findPlan(ctx.db, parsed.data.id, ctx.userId, ctx.locale);

  if (plan === undefined) return null;

  const started = plan.started_at === null ? "" : ` · ${startedLabel(ctx.locale)}`;

  return {
    run: plan.updated_at,
    summary: `${plan.title} · ${calendarDate(plan.planned_on, ctx.locale)}${started}`,
  };
}

/** The series card fixes the preview revision, so a later apply can only match this preview. */
async function seriesDetails(ctx: ToolContext, args: ToolArguments): Promise<ToolDetails | null> {
  const parsed = seriesApplyInput.safeParse(args);

  if (!parsed.success) return null;

  const input = parsed.data;
  const preview = await seriesPreview(ctx, input);

  if (preview === null || preview.conflicts.length > 0 || preview.revision !== input.revision)
    return null;

  const weekdays = input.change.kind === "weekdays" ? input.change.weekdays : undefined;

  const exercises =
    input.change.kind === "exercises" ? await exerciseLines(ctx, input.change.exercises) : [];

  if (exercises === null) return null;

  const skipped = await Promise.all(
    (input.skip_plan_ids ?? []).map(async (id) => {
      const entry = preview.entries.find((item) => item.plan_id === id);

      if (entry !== undefined) return entry.from_on;
      const plan = await findPlan(ctx.db, id, ctx.userId, ctx.locale);

      return plan?.planned_on ?? null;
    }),
  );

  if (skipped.some((date) => date === null)) return null;

  const facts = {
    source: preview.source.title,
    skipped: skipped.flatMap((date) => (date === null ? [] : [date])),
    exercises,
  };

  return {
    run: preview.revision,
    summary:
      weekdays === undefined
        ? seriesSummary({ ...preview, ...facts }, input.week_start, ctx.locale)
        : seriesSummary({ ...preview, ...facts, weekdays }, input.week_start, ctx.locale),
  };
}

/**
 * The card for an MCP tool with its own confirmation path; null refuses it, undefined leaves it
 * to the generic argument summary.
 */
export async function toolDetails(
  ctx: ToolContext,
  name: string,
  args: ToolArguments,
): Promise<ToolDetails | null | undefined> {
  const unit = await unitDetails(ctx, name, args);

  return unit === undefined && name === "apply_plan_series" ? seriesDetails(ctx, args) : unit;
}
