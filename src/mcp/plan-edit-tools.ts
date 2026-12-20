import { berlinToday } from "../domain/dates";
import {
  planIdInput,
  planPatchInput,
  seriesApplyInput,
  seriesPreviewInput,
} from "../services/ai-schema";
import { cancelPlan, patchPlan, startPlan } from "../services/plan-editing";
import { applySeries, previewSeries } from "../services/plan-series";
import type { ToolContext, ToolRegistration, ToolRegistry } from "./tool-kit";
import { READ_ONLY, WRITE, toolError, toolResult } from "./tool-kit";

function nowIso(context: ToolContext): string {
  return new Date(context.clock()).toISOString();
}

/** The plain workout lock: only the server's started_at protects a unit on other devices. */
function unitTools(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "start_plan",
    title: "Start a workout",
    description:
      "Marks one planned workout as started, so no device can move, edit, delete or log it until it is cancelled. Idempotent. Read list_plans detail first: only its started_at means a unit is started.",
    annotations: WRITE,
    input: planIdInput,
    run: async (input) => {
      const result = await startPlan(
        context.db,
        input.id,
        context.userId,
        nowIso(context),
        context.locale,
      );

      if (!result.ok) return toolError(result.body.error.code, result.body.error.message);

      return toolResult(result.replay ? "Already started." : "Workout started.", {
        ...result.plan,
      });
    },
  });

  registry.add({
    name: "cancel_plan",
    title: "Cancel a started workout",
    description:
      "Clears the start lock of one workout, so it can be moved or edited again. Idempotent. It keeps its origin and edit history.",
    annotations: WRITE,
    input: planIdInput,
    run: async (input) => {
      const result = await cancelPlan(
        context.db,
        input.id,
        context.userId,
        nowIso(context),
        context.locale,
      );

      if (!result.ok) return toolError(result.body.error.code, result.body.error.message);

      return toolResult(result.replay ? "Already cancelled." : "Workout cancelled.", {
        ...result.plan,
      });
    },
  });
}

/** One-unit move/edit through the shared PATCH rules: revision, start lock, program exception. */
function patchTool(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "patch_plan",
    title: "Move or edit a workout",
    description:
      "Move one planned workout to another day of the same week, or replace its title, notes and exercises. expected_updated_at is the plan's updated_at from list_plans detail: a stale value changes nothing. A started unit is refused; cancel it first.",
    annotations: WRITE,
    input: planPatchInput,
    run: async (input) => {
      const { id, ...patch } = input;

      const result = await patchPlan(context.db, id, context.userId, patch, {
        now: context.clock(),
        today: berlinToday(context.clock()),
        locale: context.locale,
      });

      return result.ok
        ? toolResult("Workout updated.", { ...result.plan })
        : toolError(result.body.error.code, result.body.error.message);
    },
  });
}

/** Preview and apply of one series change; the revision is the preview's, never a guessed one. */
function seriesTools(registry: ToolRegistry, context: ToolContext): void {
  registry.add({
    name: "preview_plan_series",
    title: "Preview a series change",
    description:
      "Read-only. Shows what changing a routine (template_id) or running program (program_run_id) would do: entries from_on → to_on, plans kept with a reason (today, started, edited, status, unchanged), creates, conflicts, and the revision apply needs. week_start (a Monday) limits the change to that week; omit it for a permanent change. skip_plan_ids deliberately omits those plans: they become skipped and do not count as A/B training. Changing exercises for a program edits only the same A/B position.",
    annotations: READ_ONLY,
    input: seriesPreviewInput,
    run: async (input) => {
      const result = await previewSeries(
        context.db,
        input,
        context.userId,
        berlinToday(context.clock()),
        context.locale,
      );

      if (!result.ok) return toolError(result.body.error.code, result.body.error.message);

      const { preview } = result;
      const scope = input.week_start === undefined ? "Permanent" : `Only ${input.week_start}`;
      const counts = `${preview.summary.move} move, ${preview.summary.edit} edit, ${preview.summary.skip} skip, ${preview.summary.keep} keep, ${preview.summary.create} create, ${preview.conflicts.length} conflict`;

      return toolResult(`${scope}: ${counts}.`, { ...preview });
    },
  });

  registry.add({
    name: "apply_plan_series",
    title: "Apply a series change",
    description:
      "Applies exactly the previewed change. Pass the revision from preview_plan_series with the same source, change, week_start and skip_plan_ids. A stale_preview or series_conflict error changes nothing: preview again. Keeps started, edited, done, skipped and deleted occurrences.",
    annotations: WRITE,
    input: seriesApplyInput,
    run: async (input) => {
      const result = await applySeries(
        context.db,
        input,
        context.userId,
        berlinToday(context.clock()),
        nowIso(context),
        context.locale,
      );

      if (!result.ok) return toolError(result.body.error.code, result.body.error.message);

      return toolResult("Applied.", { ...result.applied });
    },
  });
}

export const planEditTools: ToolRegistration = (registry, context) => {
  unitTools(registry, context);
  patchTool(registry, context);
  seriesTools(registry, context);
};
