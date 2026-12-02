import { describe, expect, it } from "vitest";

import { createWarmUp, firstIssue, ROWING } from "./cardio-flow";
import { NOW, plansOf, sendAt, TemplateSchema } from "./template-flow";
import { createStrength, GLOBAL_EXERCISE_ID, send, userToken } from "./training-flow";

/** A routine on Thursdays: a five-minute row at level 4, then two squat sets of 8 at 50 kg. */
function warmUpTemplate(weights: "progressive" | "fixed"): string {
  return JSON.stringify({
    title: "Beine mit Aufwärmen",
    weekdays: [4],
    weights,
    exercises: [
      { exercise_id: ROWING, sets: [{ duration_s: 300, level: 4 }] },
      {
        exercise_id: GLOBAL_EXERCISE_ID,
        sets: [
          { reps: 8, weight_kg: 50 },
          { reps: 8, weight_kg: 50 },
        ],
      },
    ],
  });
}

async function createWarmUpTemplate(token: string, weights: "progressive" | "fixed") {
  const response = await sendAt(NOW, token, "POST", "/api/templates", warmUpTemplate(weights));
  expect(response.status).toBe(201);

  return TemplateSchema.parse(await response.json());
}

describe("cardio in templates", () => {
  it("stores a warm-up interval with reps 1 and no weight", async () => {
    const token = await userToken("tc-store");
    const template = await createWarmUpTemplate(token, "fixed");

    expect(template.exercises[0]?.sets).toMatchObject([
      { reps: 1, weight_kg: null, duration_s: 300, distance_m: null, level: 4 },
    ]);
    expect(template.exercises[1]?.sets[0]).toMatchObject({
      reps: 8,
      weight_kg: 50,
      duration_s: null,
    });
  });

  it("refuses a warm-up without duration and a strength set with duration", async () => {
    const token = await userToken("tc-refuse");

    const noDuration = JSON.stringify({
      title: "x",
      exercises: [{ exercise_id: ROWING, sets: [{ level: 3 }] }],
    });

    const strengthDuration = JSON.stringify({
      title: "x",
      exercises: [{ exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 8, duration_s: 60 }] }],
    });

    expect(await firstIssue(token, "/api/templates", noDuration)).toBe(
      "exercises.0.sets.0.duration_s",
    );
    expect(await firstIssue(token, "/api/templates", strengthDuration)).toBe(
      "exercises.0.sets.0.duration_s",
    );
  });

  it("checks replaced exercises in a patch by kind", async () => {
    const token = await userToken("tc-patch");
    const template = await createWarmUpTemplate(token, "fixed");
    const path = "/api/templates/" + template.id;
    const bad = JSON.stringify({ exercises: [{ exercise_id: ROWING, sets: [{ reps: 5 }] }] });

    expect((await send(token, "PATCH", path, bad)).status).toBe(400);
  });
});

describe("cardio in routines and session templates", () => {
  it("copies duration and level into routine plans and never weights them", async () => {
    const token = await userToken("tc-routine");

    // A logged session with a warm-up first and a squat at 60 kg second.
    await createWarmUp(token, [{ duration_s: 600, level: 7 }]);
    await createWarmUpTemplate(token, "progressive");

    const [plan] = await plansOf(token);

    expect(plan?.exercises[0]?.sets).toMatchObject([
      { reps: 1, weight_kg: null, duration_s: 300, level: 4 },
    ]);
    expect(plan?.exercises[1]?.sets.map((set) => set.weight_kg)).toEqual([60, 60]);
  });

  it("copies the logged cardio interval into a template from a session", async () => {
    const token = await userToken("tc-from");
    const session = await createWarmUp(token, [{ duration_s: 420, distance_m: 1500, level: 5 }]);
    const body = JSON.stringify({ title: "Wie gestern" });
    const response = await send(token, "POST", "/api/sessions/" + session.id + "/template", body);

    expect(response.status).toBe(201);

    const template = TemplateSchema.parse(await response.json());

    expect(template.exercises[0]?.sets).toMatchObject([
      { reps: 1, weight_kg: null, duration_s: 420, distance_m: 1500, level: 5, rest_seconds: 120 },
    ]);
    expect(template.exercises[1]?.sets).toMatchObject([
      { reps: 8, weight_kg: 60, duration_s: null },
    ]);
  });

  it("keeps strength templates from older apps working without interval fields", async () => {
    const token = await userToken("tc-compat");
    await createStrength(token, "2026-11-30");

    const legacy = JSON.stringify({
      title: "Alt",
      exercises: [{ exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 8, weight_kg: 50 }] }],
    });

    expect((await send(token, "POST", "/api/templates", legacy)).status).toBe(201);
  });
});
