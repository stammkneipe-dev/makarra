import { expect, it } from "vitest";
import { z } from "zod";
import { card, confirm } from "../src/services/ai-actions";
import { now, setup } from "./ai-flow";
import {
  firstPlanInWeek,
  planDate,
  preview,
  readDays,
  tokenOf,
  type SeriesRequest,
} from "./coach-plan-edit-flow";
import { startRun } from "./program-run-flow";
import { send } from "./training-flow";

it("fixes the series revision and the week scope on the proposal", async () => {
  const { ctx, token } = await setup("ai-plan-series");
  const run = await startRun(token, { weekdays: [1, 3, 5] }, now);

  const change: SeriesRequest = {
    source: { kind: "program", program_run_id: run.id },
    change: { kind: "weekdays", weekdays: [2, 4, 6] },
  };

  const weekStart = "2026-12-21";
  const week = await preview(ctx, { ...change, week_start: weekStart });

  const moved = z
    .object({ plan_id: z.string(), from_on: z.string(), to_on: z.string() })
    .parse(week.entries.find((entry) => entry.action === "move"));

  const weekCard = await card(ctx, {
    kind: "tool",
    name: "apply_plan_series",
    input: JSON.stringify({ ...change, week_start: weekStart, revision: week.revision }),
  });

  expect(weekCard?.summary.startsWith("Only this week")).toBe(true);
  // Nothing is written before the confirmation.
  expect(await planDate(token, moved.plan_id)).toBe(moved.from_on);
  expect(await confirm(ctx, tokenOf(weekCard), false)).toBe(true);
  expect(await planDate(token, moved.plan_id)).toBe(moved.to_on);
  // The week moved its plans; the program keeps its weekdays.
  expect(await readDays(token, run.id)).toEqual([1, 3, 5]);

  const stale = await card(ctx, {
    kind: "tool",
    name: "apply_plan_series",
    input: JSON.stringify({ ...change, week_start: weekStart, revision: "0".repeat(64) }),
  });

  expect(stale).toBeNull();
});

it("changes the program permanently only after confirmation", async () => {
  const { ctx, token } = await setup("ai-plan-permanent");
  const run = await startRun(token, { weekdays: [1, 3, 5] }, now);

  const change: SeriesRequest = {
    source: { kind: "program", program_run_id: run.id },
    change: { kind: "weekdays", weekdays: [2, 4, 6] },
  };

  const permanent = await preview(ctx, change);

  const permanentCard = await card(ctx, {
    kind: "tool",
    name: "apply_plan_series",
    input: JSON.stringify({ ...change, revision: permanent.revision }),
  });

  expect(permanentCard?.summary.startsWith("Permanent")).toBe(true);
  expect(permanentCard?.summary).toContain("Tuesday");
  expect(await readDays(token, run.id)).toEqual([1, 3, 5]);
  expect(await confirm(ctx, tokenOf(permanentCard), false)).toBe(true);
  expect(await readDays(token, run.id)).toEqual([2, 4, 6]);
});

it("refuses a series confirmation after its preview changed", async () => {
  const { ctx, token } = await setup("ai-plan-stale");
  const run = await startRun(token, { weekdays: [1, 3, 5] }, now);
  const source = { kind: "program", program_run_id: run.id } as const;

  const first = await preview(ctx, { source, change: { kind: "weekdays", weekdays: [2, 4, 6] } });

  const staleCard = await card(ctx, {
    kind: "tool",
    name: "apply_plan_series",
    input: JSON.stringify({
      source,
      change: { kind: "weekdays", weekdays: [2, 4, 6] },
      revision: first.revision,
    }),
  });

  const second = await preview(ctx, { source, change: { kind: "weekdays", weekdays: [2, 5, 7] } });

  const secondCard = await card(ctx, {
    kind: "tool",
    name: "apply_plan_series",
    input: JSON.stringify({
      source,
      change: { kind: "weekdays", weekdays: [2, 5, 7] },
      revision: second.revision,
    }),
  });

  expect(await readDays(token, run.id)).toEqual([1, 3, 5]);
  expect(await confirm(ctx, tokenOf(secondCard), false)).toBe(true);
  expect(await confirm(ctx, tokenOf(staleCard), false)).toBe(false);
  expect(await readDays(token, run.id)).toEqual([2, 5, 7]);
});

it("skips only the chosen plans and shows them in the card", async () => {
  const { ctx, token } = await setup("ai-plan-skip");
  const run = await startRun(token, { weekdays: [1, 3, 5] }, now);
  const weekStart = "2026-12-21";
  const weekEnd = "2026-12-27";

  const target = await firstPlanInWeek(token, weekStart, weekEnd);

  const change: SeriesRequest = {
    source: { kind: "program", program_run_id: run.id },
    change: { kind: "weekdays", weekdays: [2, 4, 6] },
    week_start: weekStart,
    skip_plan_ids: [target],
  };

  const previewed = await preview(ctx, change);

  const skipCard = await card(ctx, {
    kind: "tool",
    name: "apply_plan_series",
    input: JSON.stringify({ ...change, revision: previewed.revision }),
  });

  const status = async () =>
    z
      .object({ status: z.string() })
      .parse(await (await send(token, "GET", "/api/plans/" + target)).json()).status;

  expect(skipCard?.summary).toContain("1 skipped");
  expect(skipCard?.summary).toContain("skipped:");
  expect(await status()).toBe("planned");
  expect(await confirm(ctx, tokenOf(skipCard), false)).toBe(true);
  expect(await status()).toBe("skipped");
});

it("shows a permanent exercise change with names and targets, even without moves", async () => {
  const { ctx, token } = await setup("ai-plan-series-exercise");
  const run = await startRun(token, { weekdays: [1, 3, 5] }, now);
  const planId = await firstPlanInWeek(token, "2026-12-21", "2026-12-27");

  const change: SeriesRequest = {
    source: { kind: "program", program_run_id: run.id },
    change: {
      kind: "exercises",
      plan_id: planId,
      exercises: [
        {
          exercise_id: "dumbbell-bench-press",
          sets: [
            { reps: 8, weight_kg: 40, rest_seconds: 90 },
            { reps: 6, weight_kg: 40, rest_seconds: 90 },
          ],
        },
      ],
    },
  };

  const previewed = await preview(ctx, change);

  const exerciseCard = await card(ctx, {
    kind: "tool",
    name: "apply_plan_series",
    input: JSON.stringify({ ...change, revision: previewed.revision }),
  });

  expect(previewed.summary.move).toBe(0);
  expect(exerciseCard?.summary.startsWith("Permanent")).toBe(true);
  expect(exerciseCard?.summary).toContain(previewed.source.title);
  expect(exerciseCard?.summary).toContain("Dumbbell Bench Press");
  expect(exerciseCard?.summary).toContain("8");
  expect(exerciseCard?.summary).toContain("6");
  expect(exerciseCard?.summary).toContain("40 kg");
  expect(exerciseCard?.summary).toContain("90 s");
});
