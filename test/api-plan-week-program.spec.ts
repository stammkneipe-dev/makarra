import { describe, expect, it } from "vitest";

import { runCron, runPlans, startRun } from "./program-run-flow";
import { applyOk, previewSeries } from "./series-flow";
import { exerciseById, entryOf, planOn } from "./plan-edit-flow";
import { userToken } from "./training-flow";

const NEXT_WEEK = Date.UTC(2026, 11, 9, 12);
const SECOND = "barbell-deadlift";
const THIRD = "barbell-bench-press-medium-grip";

describe("a week-only program exercise edit", () => {
  it("survives generator runs and a later permanent change", async () => {
    const token = await userToken("ps-week-program-ex");
    const run = await startRun(token, { weekdays: [1, 3, 5] });

    await runCron(NEXT_WEEK);

    const plans = await runPlans(token, run.id);
    const sourcePlan = planOn(plans, "2026-12-07");
    const nextA = planOn(plans, "2026-12-09");
    const source = { kind: "program", program_run_id: run.id } as const;

    const week = {
      source,
      change: {
        kind: "exercises" as const,
        plan_id: String(sourcePlan?.id),
        exercises: [{ exercise_id: SECOND, sets: [{ reps: 6 }] }],
      },
      week_start: "2026-12-07",
    };

    const preview = await previewSeries(token, week);

    expect(entryOf(preview.entries, nextA?.id)?.action).toBe("edit");

    await applyOk(token, { ...week, revision: preview.revision });
    await runCron(NEXT_WEEK);
    await runCron(NEXT_WEEK);

    expect(exerciseById(await runPlans(token, run.id), nextA?.id)).toBe(SECOND);

    const permanent = {
      source,
      change: {
        kind: "exercises" as const,
        plan_id: String(sourcePlan?.id),
        exercises: [{ exercise_id: THIRD, sets: [{ reps: 5 }] }],
      },
    };

    const second = await previewSeries(token, permanent);

    expect(entryOf(second.entries, nextA?.id)?.reason).toBe("edited");

    await applyOk(token, { ...permanent, revision: second.revision });

    expect(exerciseById(await runPlans(token, run.id), nextA?.id)).toBe(SECOND);
  });
});
