import { describe, expect, it } from "vitest";

import { createProgram, customProgramBody } from "./program-flow";
import { runPlans, startRun } from "./program-run-flow";
import { numbersOf, PAIR, refusalPath, ROWER, templateJson } from "./superset-flow";
import { NOW, sendAt, TemplateSchema } from "./template-flow";
import { userToken } from "./training-flow";

const PAIR_PROGRAM = customProgramBody({
  sessions_per_week: 1,
  weeks: 2,
  workouts: [
    {
      title: "A",
      exercises: [
        { exercise_id: "barbell-bench-press-medium-grip", sets: 3, reps: 8, superset: 1 },
        { exercise_id: "bent-over-barbell-row", sets: 2, reps: 10, superset: 1 },
        { exercise_id: "barbell-squat", sets: 3, reps: 5 },
      ],
    },
  ],
});

describe("supersets in programs", () => {
  it("stores groups on program entries and copies them into run plans", async () => {
    const token = await userToken("ps-copy");
    const program = await createProgram(token, PAIR_PROGRAM);
    const run = await startRun(token, { program_id: program.id, weekdays: [3] });
    const [plan] = await runPlans(token, run.id);

    expect(numbersOf(program.workouts[0]?.exercises)).toEqual([1, 1, null]);
    expect(run.workouts[0]?.supersets).toEqual([1, 1, null]);
    expect(numbersOf(plan?.exercises)).toEqual([1, 1, null]);
  });

  it("copies a template's groups into a program workout", async () => {
    const token = await userToken("ps-template");
    const created = await sendAt(NOW, token, "POST", "/api/templates", templateJson(PAIR));
    const template = TemplateSchema.parse(await created.json());
    const body = customProgramBody({ workouts: [{ title: "A", template_id: template.id }] });

    const program = await createProgram(token, body);

    expect(numbersOf(program.workouts[0]?.exercises)).toEqual([1, 1, null]);
  });

  it("refuses cardio in a program superset", async () => {
    const token = await userToken("ps-refuse");

    const body = customProgramBody({
      workouts: [
        {
          title: "A",
          exercises: [
            { exercise_id: "barbell-squat", sets: 3, reps: 5, superset: 1 },
            { exercise_id: ROWER, sets: 1, duration_s: 300, superset: 1 },
          ],
        },
      ],
    });

    expect(await refusalPath(token, "POST", "/api/programs", body)).toEqual({
      status: 400,
      path: "workouts.0.exercises.1.superset",
    });
  });
});
