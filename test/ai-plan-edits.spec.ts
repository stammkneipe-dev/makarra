import { expect, it } from "vitest";
import { z } from "zod";
import { card, confirm } from "../src/services/ai-actions";
import { now, setup } from "./ai-flow";
import { createWorkout, tokenOf } from "./coach-plan-edit-flow";
import { startRun } from "./program-run-flow";
import { send } from "./training-flow";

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

const EditedSchema = z.object({
  planned_on: z.string(),
  started_at: z.string().nullable(),
  exercises: z.array(z.object({ sets: z.array(z.object({ reps: z.number() })) })),
});

it("moves one unit and refuses the stale second move", async () => {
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
  expect((await read()).planned_on).toBe("2026-12-22");
  expect(await confirm(ctx, tokenOf(first), false)).toBe(true);
  expect((await read()).planned_on).toBe("2026-12-23");
  expect(await confirm(ctx, tokenOf(second), false)).toBe(false);
});

it("edits exercises and locks a started unit", async () => {
  const { ctx, token } = await setup("ai-plan-edit");
  const plan = await createWorkout(token, "2026-12-22");

  const read = async () =>
    EditedSchema.parse(await (await send(token, "GET", "/api/plans/" + plan.id)).json());

  const exercises = [{ exercise_id: "barbell-squat", sets: [{ reps: 5, rest_seconds: 90 }] }];

  const edit = await card(ctx, {
    kind: "tool",
    name: "patch_plan",
    input: JSON.stringify({ id: plan.id, exercises }),
  });

  expect(edit?.summary).toContain("Barbell Squat");
  expect(edit?.summary).toContain("5");
  expect(edit?.summary).toContain("90 s rest");
  expect((await read()).exercises[0]?.sets[0]?.reps).not.toBe(5);
  expect(await confirm(ctx, tokenOf(edit), false)).toBe(true);
  expect((await read()).exercises[0]?.sets[0]?.reps).toBe(5);

  const renamed = await card(ctx, {
    kind: "tool",
    name: "patch_plan",
    input: JSON.stringify({ id: plan.id, title: "Push", notes: "Leicht" }),
  });

  expect(renamed?.summary).toContain("→ Push");
  expect(renamed?.summary).toContain("Leicht");
  expect(await confirm(ctx, tokenOf(renamed), false)).toBe(true);

  const start = await card(ctx, {
    kind: "tool",
    name: "start_plan",
    input: JSON.stringify({ id: plan.id }),
  });

  expect(await confirm(ctx, tokenOf(start), false)).toBe(true);

  const day = {
    date: "2026-12-23",
    title: "Neu",
    exercises: [{ id: "barbell-squat", sets: 2, reps: 6, rest: 60 }],
  };

  expect(await card(ctx, { kind: "edit", id: plan.id, day })).toBeNull();
});

it("edits one program unit as an exception and keeps its program link", async () => {
  const { ctx, token } = await setup("ai-plan-program-edit");
  const run = await startRun(token, { weekdays: [1, 3, 5] }, now);
  const response = await send(token, "GET", "/api/plans");

  const plan = z
    .object({
      plans: z.array(
        z.object({ id: z.string(), planned_on: z.string(), program_run_id: z.string().nullable() }),
      ),
    })
    .parse(await response.json())
    .plans.find((item) => item.program_run_id === run.id);

  const id = z.string().parse(plan?.id);

  const day = {
    date: z.string().parse(plan?.planned_on),
    title: "Locker",
    exercises: [{ id: "barbell-squat", sets: 2, reps: 6, rest: 60 }],
  };

  const editCard = await card(ctx, { kind: "edit", id, day });

  expect(editCard?.summary).toContain("Only this workout");
  expect(await confirm(ctx, tokenOf(editCard), false)).toBe(true);

  const read = z
    .object({
      program_run_id: z.string().nullable(),
      exercises: z.array(z.object({ exercise_id: z.string() })),
    })
    .parse(await (await send(token, "GET", "/api/plans/" + id)).json());

  expect(read.program_run_id).toBe(run.id);
  expect(read.exercises).toEqual([{ exercise_id: "barbell-squat" }]);
});
