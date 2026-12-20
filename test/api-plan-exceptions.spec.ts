import { describe, expect, it } from "vitest";
import { z } from "zod";

import { createTemplate, NOW, plansOf, sendAt, TemplateSchema } from "./template-flow";
import { runCron, runPlans, startRun } from "./program-run-flow";
import { applyOk, previewSeries } from "./series-flow";
import { GLOBAL_EXERCISE_ID, createExercise, userToken } from "./training-flow";
import {
  datesOf,
  entryOf,
  exerciseById,
  planOn,
  sessionsOf,
  startedById,
  uniqueDates,
} from "./plan-edit-flow";

const NEXT_WEEK = Date.UTC(2026, 11, 9, 12);

const runReadSchema = z.object({ weekdays: z.array(z.number()) });

async function startedProgram(token: string, on: string) {
  const run = await startRun(token, { weekdays: [1, 3, 5] });
  const plans = await runPlans(token, run.id);
  const plan = planOn(plans, on);

  await sendAt(NOW, token, "POST", "/api/plans/" + String(plan?.id) + "/start", "{}");

  return { run, plans, plan };
}

describe("program series", () => {
  it("remaps weekdays, keeps a started unit, and keeps the A/B order", async () => {
    const token = await userToken("ps-program");
    const { run, plan } = await startedProgram(token, "2026-12-02");
    const source = { kind: "program", program_run_id: run.id } as const;
    const change = { kind: "weekdays", weekdays: [2, 4, 6] } as const;
    const preview = await previewSeries(token, { source, change });

    expect(entryOf(preview.entries, plan?.id)?.reason).toBe("started");

    await applyOk(token, { source, change, revision: preview.revision });

    const after = await runPlans(token, run.id);

    expect(datesOf(after)).toEqual(["2026-12-02", "2026-12-05", "2026-12-08"]);
    expect(startedById(after, plan?.id)).not.toBeNull();
    expect(sessionsOf(after)).toEqual([1, 2, 3]);

    const read = await sendAt(NOW, token, "GET", "/api/program-runs/" + run.id);

    expect(runReadSchema.parse(await read.json()).weekdays).toEqual([2, 4, 6]);
  });
});

describe("keeps a started unit when the run weekdays are patched", () => {
  it("keeps a started unit when the run weekdays are patched", async () => {
    const token = await userToken("ps-run-protect");
    const run = await startRun(token, { weekdays: [1, 3, 5] });
    const friday = planOn(await runPlans(token, run.id), "2026-12-04");

    await sendAt(NOW, token, "POST", "/api/plans/" + String(friday?.id) + "/start", "{}");

    const patched = await sendAt(
      NOW,
      token,
      "PATCH",
      "/api/program-runs/" + run.id,
      JSON.stringify({ weekdays: [2, 4, 6] }),
    );

    expect(patched.status).toBe(200);

    const after = await runPlans(token, run.id);

    expect(startedById(after, friday?.id)).not.toBeNull();
    expect(uniqueDates(after)).toEqual(datesOf(after).toSorted());
  });
});

describe("replaces exercises for future A units and the run copy, not B units", () => {
  it("replaces exercises for future A units and the run copy, not B units", async () => {
    const token = await userToken("ps-program-ex");
    const own = await createExercise(token);
    const run = await startRun(token, { weekdays: [1, 3, 5] });
    const plans = await runPlans(token, run.id);
    const today = planOn(plans, "2026-12-02");
    const nextA = planOn(plans, "2026-12-07");
    const nextB = planOn(plans, "2026-12-04");
    const exercises = [{ exercise_id: own.id, sets: [{ reps: 6, weight_kg: 20 }] }];
    const source = { kind: "program", program_run_id: run.id } as const;

    const preview = await previewSeries(token, {
      source,
      change: { kind: "exercises", plan_id: String(today?.id), exercises },
    });

    expect(entryOf(preview.entries, nextA?.id)?.action).toBe("edit");
    expect(entryOf(preview.entries, nextB?.id)?.action).toBe("keep");

    await applyOk(token, {
      source,
      change: { kind: "exercises", plan_id: String(today?.id), exercises },
      revision: preview.revision,
    });

    const after = await runPlans(token, run.id);

    expect(exerciseById(after, nextA?.id)).toBe(own.id);
    expect(exerciseById(after, nextB?.id)).not.toBe(own.id);
  });
});

describe("routine exercise series", () => {});

describe("updates the routine and untouched units but keeps edited ones", () => {
  it("updates the routine and untouched units but keeps edited ones", async () => {
    const token = await userToken("ps-exercise");
    const template = await createTemplate(token, { weekdays: [3, 5] });
    const own = await createExercise(token);

    await runCron(NEXT_WEEK);

    const plans = await plansOf(token);
    const today = planOn(plans, "2026-12-02");
    const friday = planOn(plans, "2026-12-04");
    const later = planOn(plans, "2026-12-09");

    const edited = await sendAt(
      NOW,
      token,
      "PATCH",
      "/api/plans/" + String(later?.id),
      JSON.stringify({
        expected_updated_at: later?.updated_at,
        exercises: [{ exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 3, weight_kg: 10 }] }],
      }),
    );

    expect(edited.status).toBe(200);

    const exercises = [{ exercise_id: own.id, sets: [{ reps: 6, weight_kg: 20 }] }];
    const source = { kind: "routine", template_id: template.id } as const;

    const preview = await previewSeries(token, {
      source,
      change: { kind: "exercises", plan_id: String(today?.id), exercises },
    });

    expect(entryOf(preview.entries, later?.id)?.reason).toBe("edited");

    await applyOk(token, {
      source,
      change: { kind: "exercises", plan_id: String(today?.id), exercises },
      revision: preview.revision,
    });

    const after = await plansOf(token);
    const templateRead = await sendAt(NOW, token, "GET", "/api/templates/" + template.id);

    expect(exerciseById(after, friday?.id)).toBe(own.id);
    expect(exerciseById(after, later?.id)).toBe(GLOBAL_EXERCISE_ID);
    expect(TemplateSchema.parse(await templateRead.json()).exercises[0]?.exercise_id).toBe(own.id);
  });
});

const SECOND = "barbell-deadlift";
const THIRD = "barbell-bench-press-medium-grip";
const ONE_OFF = "band-assisted-pull-up";
const FOURTH = "ab-crunch-machine";

type RoutineSource = { readonly kind: "routine"; readonly template_id: string };

async function routineWeek(prefix: string) {
  const token = await userToken(prefix);
  const template = await createTemplate(token, { weekdays: [3] });

  await runCron(NEXT_WEEK);

  return {
    token,
    template,
    source: { kind: "routine", template_id: template.id } as const,
    today: planOn(await plansOf(token), "2026-12-02"),
    next: planOn(await plansOf(token), "2026-12-09"),
  };
}

async function changeExercises(
  token: string,
  source: RoutineSource,
  planId: string | undefined,
  exerciseId: string,
) {
  const exercises = [{ exercise_id: exerciseId, sets: [{ reps: 5, weight_kg: 40 }] }];

  const body = {
    source,
    change: { kind: "exercises" as const, plan_id: String(planId), exercises },
  };

  const preview = await previewSeries(token, body);

  await applyOk(token, { ...body, revision: preview.revision });

  return preview;
}

describe("a second permanent exercise change", () => {
  it("propagates to an untouched future unit", async () => {
    const { token, source, today, next } = await routineWeek("ps-ex-twice");

    await changeExercises(token, source, today?.id, SECOND);

    const preview = await changeExercises(token, source, today?.id, THIRD);

    expect(entryOf(preview.entries, next?.id)?.action).toBe("edit");
    expect(exerciseById(await plansOf(token), next?.id)).toBe(THIRD);
  });
});

describe("a one-off exercise edit", () => {
  it("stays protected from a later permanent change", async () => {
    const { token, template, source, today, next } = await routineWeek("ps-ex-oneoff");

    await changeExercises(token, source, today?.id, SECOND);

    const edited = planOn(await plansOf(token), "2026-12-09");

    await sendAt(
      NOW,
      token,
      "PATCH",
      "/api/plans/" + String(edited?.id),
      JSON.stringify({
        expected_updated_at: edited?.updated_at,
        exercises: [{ exercise_id: ONE_OFF, sets: [{ reps: 3 }] }],
      }),
    );

    const preview = await changeExercises(token, source, today?.id, FOURTH);

    expect(entryOf(preview.entries, next?.id)?.reason).toBe("edited");
    await runCron(NOW);
    await runCron(NOW);

    const after = await plansOf(token);

    expect(exerciseById(after, next?.id)).toBe(ONE_OFF);
    expect(uniqueDates(after)).toEqual(datesOf(after).toSorted());
    expect(
      TemplateSchema.parse(
        await (await sendAt(NOW, token, "GET", "/api/templates/" + template.id)).json(),
      ).exercises[0]?.exercise_id,
    ).toBe(FOURTH);
  });
});
