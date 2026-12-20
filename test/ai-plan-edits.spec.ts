import { expect, it } from "vitest";
import { z } from "zod";
import { coachTools } from "../src/mcp/ai-tools";
import type { ToolContext } from "../src/mcp/tool-kit";
import { card, confirm } from "../src/services/ai-actions";
import { now, setup } from "./ai-flow";
import { planBody } from "./plan-flow";
import { startRun } from "./program-run-flow";
import { send } from "./training-flow";

const tokenOf = (value: { readonly token: string } | null) => z.string().parse(value?.token);

async function createWorkout(token: string, date: string) {
  const response = await send(token, "POST", "/api/plans", planBody(date));

  return z.object({ id: z.string(), title: z.string() }).parse(await response.json());
}

const UnitSchema = z.object({ started_at: z.string().nullable() });

it("locks only a real workout between start and cancel", async () => {
  const { ctx, token } = await setup("ai-plan-start");
  const plan = await createWorkout(token, "2026-12-21");
  const input = JSON.stringify({ id: plan.id });

  const read = async () =>
    UnitSchema.parse(await (await send(token, "GET", "/api/plans/" + plan.id)).json());

  expect((await read()).started_at).toBeNull();
  expect(
    await card(ctx, { kind: "tool", name: "start_plan", input: JSON.stringify({ id: "missing" }) }),
  ).toBeNull();

  const start = await card(ctx, { kind: "tool", name: "start_plan", input });

  expect(start?.summary).toContain(plan.title);
  expect(await confirm(ctx, tokenOf(start), false)).toBe(true);
  expect((await read()).started_at).not.toBeNull();

  const cancel = await card(ctx, { kind: "tool", name: "cancel_plan", input });

  expect(await confirm(ctx, tokenOf(cancel), false)).toBe(true);
  expect((await read()).started_at).toBeNull();
});

type SeriesRequest = {
  readonly source: { readonly kind: "program"; readonly program_run_id: string };
  readonly change: { readonly kind: "weekdays"; readonly weekdays: readonly number[] };
  readonly week_start?: string;
  readonly skip_plan_ids?: readonly string[];
};

async function readDays(token: string, runId: string): Promise<number[]> {
  const response = await send(token, "GET", "/api/program-runs/" + runId);

  return z.object({ weekdays: z.array(z.number()) }).parse(await response.json()).weekdays;
}

async function firstPlanInWeek(token: string, from: string, to: string): Promise<string> {
  const response = await send(token, "GET", "/api/plans");

  const plans = z
    .object({ plans: z.array(z.object({ id: z.string(), planned_on: z.string() })) })
    .parse(await response.json()).plans;

  return z
    .string()
    .parse(plans.find((plan) => plan.planned_on >= from && plan.planned_on <= to)?.id);
}

async function preview(ctx: ToolContext, body: SeriesRequest) {
  const spec = coachTools(ctx).get("preview_plan_series");
  const result = await spec?.call(JSON.stringify(body));

  return z
    .object({ revision: z.string(), conflicts: z.array(z.json()) })
    .parse(result?.structuredContent);
}

it("fixes the series revision and the week scope on the proposal", async () => {
  const { ctx, token } = await setup("ai-plan-series");
  const run = await startRun(token, { weekdays: [1, 3, 5] }, now);

  const change: SeriesRequest = {
    source: { kind: "program", program_run_id: run.id },
    change: { kind: "weekdays", weekdays: [2, 4, 6] },
  };

  const weekStart = "2026-12-21";
  const week = await preview(ctx, { ...change, week_start: weekStart });

  const weekCard = await card(ctx, {
    kind: "tool",
    name: "apply_plan_series",
    input: JSON.stringify({ ...change, week_start: weekStart, revision: week.revision }),
  });

  expect(weekCard?.summary.startsWith("Only this week")).toBe(true);
  expect(await confirm(ctx, tokenOf(weekCard), false)).toBe(true);
  // The week moved its plans; the program keeps its weekdays.
  expect(await readDays(token, run.id)).toEqual([1, 3, 5]);

  const stale = await card(ctx, {
    kind: "tool",
    name: "apply_plan_series",
    input: JSON.stringify({ ...change, week_start: weekStart, revision: "0".repeat(64) }),
  });

  expect(stale).toBeNull();

  const permanent = await preview(ctx, change);

  const permanentCard = await card(ctx, {
    kind: "tool",
    name: "apply_plan_series",
    input: JSON.stringify({ ...change, revision: permanent.revision }),
  });

  expect(permanentCard?.summary.startsWith("Permanent")).toBe(true);
  expect(await confirm(ctx, tokenOf(permanentCard), false)).toBe(true);
  expect(await readDays(token, run.id)).toEqual([2, 4, 6]);
});

const EditedSchema = z.object({
  planned_on: z.string(),
  started_at: z.string().nullable(),
  exercises: z.array(z.object({ sets: z.array(z.object({ reps: z.number() })) })),
});

it("moves and edits one unit, refusing a stale or started revision", async () => {
  const { ctx, token } = await setup("ai-plan-move");
  const plan = await createWorkout(token, "2026-12-22");

  const read = async () =>
    EditedSchema.parse(await (await send(token, "GET", "/api/plans/" + plan.id)).json());

  const move = (date: string) =>
    card(ctx, {
      kind: "tool",
      name: "patch_plan",
      input: JSON.stringify({ id: plan.id, planned_on: date }),
    });

  const first = await move("2026-12-23");
  const second = await move("2026-12-24");

  expect(first?.summary).toContain("→");
  expect(await confirm(ctx, tokenOf(first), false)).toBe(true);
  expect((await read()).planned_on).toBe("2026-12-23");
  expect(await confirm(ctx, tokenOf(second), false)).toBe(false);

  const exercises = [{ exercise_id: "barbell-squat", sets: [{ reps: 5, rest_seconds: 90 }] }];

  const edit = await card(ctx, {
    kind: "tool",
    name: "patch_plan",
    input: JSON.stringify({ id: plan.id, exercises }),
  });

  expect(await confirm(ctx, tokenOf(edit), false)).toBe(true);
  expect((await read()).exercises[0]?.sets[0]?.reps).toBe(5);

  const start = await card(ctx, {
    kind: "tool",
    name: "start_plan",
    input: JSON.stringify({ id: plan.id }),
  });

  expect(await confirm(ctx, tokenOf(start), false)).toBe(true);
  expect(await move("2026-12-25")).toBeNull();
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

  expect(skipCard?.summary).toContain("1 skipped");
  expect(await confirm(ctx, tokenOf(skipCard), false)).toBe(true);
  expect(
    z
      .object({ status: z.string() })
      .parse(await (await send(token, "GET", "/api/plans/" + target)).json()).status,
  ).toBe("skipped");
});
