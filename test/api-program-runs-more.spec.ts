import { describe, expect, it } from "vitest";
import { z } from "zod";

import { PlanSchema } from "./plan-flow";
import { createProgram, customProgramBody, RunSchema } from "./program-flow";
import {
  finishPlan,
  logSession,
  patchRun,
  readRun,
  runCron,
  runPlans,
  slots,
  startRun,
} from "./program-run-flow";
import { ExportSchema } from "./read-flow";
import { NOW, sendAt } from "./template-flow";
import { userToken } from "./training-flow";

const CurrentSchema = z.strictObject({ run: RunSchema.nullable() });

async function currentOf(token: string): Promise<z.infer<typeof RunSchema> | null> {
  const response = await sendAt(NOW, token, "GET", "/api/program-runs/current");

  return CurrentSchema.parse(await response.json()).run;
}

/** A two-session custom program, both sessions logged on Wednesday and Thursday. */
async function completedRun(token: string): Promise<z.infer<typeof RunSchema>> {
  const program = await createProgram(token, customProgramBody({ sessions_per_week: 2, weeks: 1 }));
  const start_weights = [{ exercise_id: "barbell-squat", weight_kg: 60 }];
  const run = await startRun(token, { program_id: program.id, weekdays: [3, 4], start_weights });
  const [first, second] = await runPlans(token, run.id);
  const squat = await logSession(token, "2026-12-02", ["barbell-squat"], 60);
  const row = await logSession(token, "2026-12-03", ["seated-cable-rows"], 40);

  await finishPlan(token, String(first?.id), squat);
  await finishPlan(token, String(second?.id), row);

  return readRun(token, run.id);
}

// Thursday 2026-12-03, 12:00 in Berlin.
const THURSDAY = Date.UTC(2026, 11, 3, 11);

describe("next-plan", () => {
  it("creates today's plan on a free day, renumbers later plans, and returns it again", async () => {
    const token = await userToken("pr-next");
    const run = await startRun(token, { weekdays: [5] });
    const path = "/api/program-runs/" + run.id + "/next-plan";
    const first = await sendAt(THURSDAY, token, "POST", path, "{}");

    expect(first.status).toBe(201);

    const plan = PlanSchema.parse(await first.json());

    expect(plan).toMatchObject({
      planned_on: "2026-12-03",
      program_session: 1,
      title: "Ganzkörper A",
    });
    expect(slots(await runPlans(token, run.id, THURSDAY))).toEqual([
      "2026-12-03 1 Ganzkörper A planned",
      "2026-12-04 2 Ganzkörper B planned",
    ]);

    const again = await sendAt(THURSDAY, token, "POST", path, "{}");

    expect(again.status).toBe(200);
    expect(PlanSchema.parse(await again.json()).id).toBe(plan.id);
  });
});

describe("cron and deleted plans", () => {
  it("does not bring back a deleted program plan, and rolls the horizon forward", async () => {
    const token = await userToken("pr-cron");
    const run = await startRun(token, { weekdays: [5] });
    const [friday] = await runPlans(token, run.id);

    expect((await sendAt(NOW, token, "DELETE", "/api/plans/" + String(friday?.id))).status).toBe(
      200,
    );

    await runCron(NOW);

    expect(await runPlans(token, run.id)).toEqual([]);

    await runCron(Date.UTC(2026, 11, 10, 3));

    expect(slots(await runPlans(token, run.id))).toEqual(["2026-12-11 1 Ganzkörper A planned"]);
  });
});

describe("finishing a program", () => {
  it("completes after the last session with a summary", async () => {
    const token = await userToken("pr-complete");
    const run = await completedRun(token);

    expect(run).toMatchObject({
      status: "completed",
      sessions_done: 2,
      finished_on: "2026-12-03",
      next: null,
    });
    expect(run.summary).toMatchObject({
      sessions_done: 2,
      volume_kg: 1500,
      lifts: [
        { exercise_id: "barbell-squat", start_weight_kg: 60, last_lifted_kg: 60, gained_kg: 0 },
      ],
    });
    expect(await runPlans(token, run.id)).toHaveLength(2);
  });

  it("stays current until dismissed", async () => {
    const token = await userToken("pr-dismiss");
    const run = await completedRun(token);

    expect((await currentOf(token))?.id).toBe(run.id);

    await patchRun(token, run.id, JSON.stringify({ dismissed: true }));

    expect(await currentOf(token)).toBeNull();
  });
});

describe("ending a program", () => {
  it("ending deletes open plans and keeps done ones", async () => {
    const token = await userToken("pr-end");
    const run = await startRun(token, { weekdays: [3, 5] });
    const [today] = await runPlans(token, run.id);

    await finishPlan(token, String(today?.id), null);

    const ended = await sendAt(
      NOW,
      token,
      "PATCH",
      "/api/program-runs/" + run.id,
      JSON.stringify({ status: "ended" }),
    );

    expect(RunSchema.parse(await ended.json()).status).toBe("ended");
    expect(slots(await runPlans(token, run.id))).toEqual(["2026-12-02 1 Ganzkörper A done"]);
  });
});

describe("run changes", () => {
  it("new weekdays re-plan from tomorrow and keep today's plan", async () => {
    const token = await userToken("pr-weekdays");
    const run = await startRun(token, { weekdays: [3, 5] });
    const [today] = await runPlans(token, run.id);
    const patch = JSON.stringify({ weekdays: [3, 6] });

    await patchRun(token, run.id, patch);

    const plans = await runPlans(token, run.id);

    expect(plans[0]?.id).toBe(today?.id);
    expect(slots(plans)).toEqual([
      "2026-12-02 1 Ganzkörper A planned",
      "2026-12-05 2 Ganzkörper B planned",
    ]);
  });
});

describe("repeat and export", () => {
  it("repeat_of starts with the end weights of the earlier run", async () => {
    const token = await userToken("pr-repeat");

    const run = await startRun(token, {
      start_weights: [{ exercise_id: "barbell-squat", weight_kg: 80 }],
    });

    await sendAt(
      NOW,
      token,
      "PATCH",
      "/api/program-runs/" + run.id,
      JSON.stringify({ status: "ended" }),
    );

    const again = await startRun(token, { repeat_of: run.id });

    expect(again).toMatchObject({ program_id: run.program_id, title: run.title });
    expect(again.exercises[0]).toMatchObject({ exercise_id: "barbell-squat", start_weight_kg: 80 });
  });

  it("export carries runs and own programs", async () => {
    const token = await userToken("pr-export");
    const run = await startRun(token, {});

    const document = ExportSchema.parse(
      await (await sendAt(NOW, token, "GET", "/api/export")).json(),
    );

    expect(document.program_runs.map((entry) => entry.id)).toEqual([run.id]);
    expect(document.programs).toEqual([]);
  });
});
