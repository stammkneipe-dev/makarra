import { describe, expect, it } from "vitest";
import { z } from "zod";

import { createProgram, customProgramBody } from "./program-flow";
import { finishPlan, readRun, runPlans, startRun } from "./program-run-flow";
import { NOW, sendAt, TemplateSchema } from "./template-flow";
import { failure, userToken } from "./training-flow";

const IdSchema = z.object({ id: z.string() });

const SQUAT_WARMUPS = [
  { reps: 8, weight_kg: 20 },
  { reps: 5, weight_kg: 40, rest_seconds: 90 },
];

const STORED_WARMUPS = [
  { reps: 8, weight_kg: 20, rest_seconds: 60 },
  { reps: 5, weight_kg: 40, rest_seconds: 90 },
];

function warmupProgram(): string {
  return customProgramBody({
    sessions_per_week: 1,
    weeks: 2,
    workouts: [
      {
        title: "A",
        exercises: [{ exercise_id: "barbell-squat", sets: 3, reps: 5, warmup_sets: SQUAT_WARMUPS }],
      },
    ],
  });
}

/** Two heavy warm-ups (would meet the target), then only two work sets: a miss. */
async function logWarmupsAndShortWork(token: string): Promise<string> {
  const exercises = [
    {
      exercise_id: "barbell-squat",
      warmup_sets: [
        { reps: 5, weight_kg: 60 },
        { reps: 5, weight_kg: 60 },
      ],
      sets: [
        { reps: 5, weight_kg: 60 },
        { reps: 5, weight_kg: 60 },
      ],
    },
  ];

  const json = JSON.stringify({ type: "strength", performed_on: "2026-12-02", exercises });
  const response = await sendAt(NOW, token, "POST", "/api/sessions", json);

  return IdSchema.parse(await response.json()).id;
}

describe("warm-up sets in programs", () => {
  it("stores warm-up targets and copies them into the run's plans unchanged", async () => {
    const token = await userToken("pw-copy");
    const program = await createProgram(token, warmupProgram());

    expect(program.workouts[0]?.exercises[0]?.warmup_sets).toEqual(STORED_WARMUPS);

    const start_weights = [{ exercise_id: "barbell-squat", weight_kg: 60 }];
    const run = await startRun(token, { program_id: program.id, weekdays: [3], start_weights });
    const [plan] = await runPlans(token, run.id);

    expect(run.exercises[0]?.warmup_sets).toEqual(STORED_WARMUPS);
    expect(plan?.exercises[0]?.warmup_sets).toMatchObject([
      { reps: 8, weight_kg: 20, rest_seconds: 60, warmup: true },
      { reps: 5, weight_kg: 40, rest_seconds: 90, warmup: true },
    ]);
    expect(plan?.exercises[0]?.sets).toHaveLength(3);
  });

  it("does not count logged warm-ups as completed work sets", async () => {
    const token = await userToken("pw-count");
    const program = await createProgram(token, warmupProgram());
    const start_weights = [{ exercise_id: "barbell-squat", weight_kg: 60 }];
    const run = await startRun(token, { program_id: program.id, weekdays: [3], start_weights });
    const [plan] = await runPlans(token, run.id);

    await finishPlan(token, String(plan?.id), await logWarmupsAndShortWork(token));

    const after = await readRun(token, run.id);

    expect(after.sessions_done).toBe(1);
    expect(after.exercises[0]).toMatchObject({ weight_kg: 60, fail_streak: 1 });
  });
});

describe("warm-up sets from templates and on cardio", () => {
  it("copies a template's warm-ups and refuses warm-ups on cardio", async () => {
    const token = await userToken("pw-template");

    const templateJson = JSON.stringify({
      title: "Beine",
      exercises: [
        {
          exercise_id: "barbell-squat",
          warmup_sets: [{ reps: 8, weight_kg: 20 }],
          sets: [{ reps: 5, weight_kg: 60 }],
        },
      ],
    });

    const created = await sendAt(NOW, token, "POST", "/api/templates", templateJson);
    const template = TemplateSchema.parse(await created.json());

    const program = await createProgram(
      token,
      customProgramBody({ workouts: [{ title: "Beine", template_id: template.id }] }),
    );

    expect(program.workouts[0]?.exercises[0]?.warmup_sets).toEqual([
      { reps: 8, weight_kg: 20, rest_seconds: 60 },
    ]);

    const cardio = customProgramBody({
      workouts: [
        {
          title: "A",
          exercises: [
            { exercise_id: "rowing-machine", sets: 1, duration_s: 300, warmup_sets: [{ reps: 1 }] },
          ],
        },
      ],
    });

    expect(await failure(token, "POST", "/api/programs", cardio)).toEqual({
      status: 400,
      code: "validation",
    });
  });
});
