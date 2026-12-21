import { describe, expect, it } from "vitest";
import { z } from "zod";

import { PlanSchema } from "./plan-flow";
import { ProfileSchema } from "./read-flow";
import { TemplateSchema, templateBody } from "./template-flow";
import { failure, GLOBAL_EXERCISE_ID, send, userToken } from "./training-flow";

const VALIDATION = { status: 400, code: "validation" };

const ProposalSchema = z.object({
  proposal: z.array(z.object({ exercise: z.object({ id: z.string() }) })),
});

type PlanExerciseBody = Readonly<{
  exercise_id: string;
  sets: readonly Readonly<{ reps: number }>[];
}>;

async function markJoints(token: string, joints: readonly string[]): Promise<void> {
  const response = await send(
    token,
    "PATCH",
    "/api/profile",
    JSON.stringify({ limited_joints: joints }),
  );

  expect(response.status).toBe(200);
}

function planBody(exercises: readonly PlanExerciseBody[]): string {
  return JSON.stringify({ planned_on: "2026-12-02", title: "Einschränkung", exercises });
}

function exerciseIds(entries: readonly Readonly<{ exercise_id: string }>[]): string[] {
  return entries.map((entry) => entry.exercise_id);
}

describe("profile limitations", () => {
  it("defaults to none, stores known joints, and refuses an unknown one", async () => {
    const token = await userToken("lim-profile");

    const first = ProfileSchema.parse(await (await send(token, "GET", "/api/profile")).json());

    expect(first.limited_joints).toEqual([]);

    await markJoints(token, ["knee", "lower_back"]);

    const patched = ProfileSchema.parse(await (await send(token, "GET", "/api/profile")).json());

    expect(patched.limited_joints).toEqual(["knee", "lower_back"]);

    expect(
      await failure(token, "PATCH", "/api/profile", JSON.stringify({ limited_joints: ["tail"] })),
    ).toEqual(VALIDATION);
  });
});

describe("new plans", () => {
  it("leaves a knee-loading exercise out and keeps a safe one", async () => {
    const token = await userToken("lim-plan");

    await markJoints(token, ["knee"]);

    const created = await send(
      token,
      "POST",
      "/api/plans",
      planBody([
        { exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 5 }] },
        { exercise_id: "barbell-bench-press-medium-grip", sets: [{ reps: 5 }] },
      ]),
    );

    expect(created.status).toBe(201);
    expect(exerciseIds(PlanSchema.parse(await created.json()).exercises)).toEqual([
      "barbell-bench-press-medium-grip",
    ]);
  });

  it("refuses when every exercise loads a marked joint", async () => {
    const token = await userToken("lim-plan-empty");

    await markJoints(token, ["knee"]);

    expect(
      await failure(
        token,
        "POST",
        "/api/plans",
        planBody([{ exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 5 }] }]),
      ),
    ).toEqual(VALIDATION);
  });
});

describe("existing plans", () => {
  it("leaves a plan from before the limitation unchanged", async () => {
    const token = await userToken("lim-existing");

    const created = await send(
      token,
      "POST",
      "/api/plans",
      planBody([{ exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 5 }] }]),
    );

    const plan = PlanSchema.parse(await created.json());

    await markJoints(token, ["knee"]);

    const read = await send(token, "GET", "/api/plans/" + plan.id);

    expect(exerciseIds(PlanSchema.parse(await read.json()).exercises)).toEqual([
      GLOBAL_EXERCISE_ID,
    ]);
  });
});

describe("new templates", () => {
  it("filters a knee-loading exercise and refuses when all load it", async () => {
    const token = await userToken("lim-template");

    await markJoints(token, ["knee"]);

    expect(await failure(token, "POST", "/api/templates", templateBody({}))).toEqual(VALIDATION);

    const created = await send(
      token,
      "POST",
      "/api/templates",
      templateBody({
        exercises: [
          { exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 8 }] },
          { exercise_id: "barbell-bench-press-medium-grip", sets: [{ reps: 8 }] },
        ],
      }),
    );

    expect(created.status).toBe(201);
    expect(exerciseIds(TemplateSchema.parse(await created.json()).exercises)).toEqual([
      "barbell-bench-press-medium-grip",
    ]);
  });
});

describe("session proposal", () => {
  it("drops a knee-loading exercise and proposes a reviewed alternative", async () => {
    const token = await userToken("lim-proposal");

    await markJoints(token, ["knee"]);

    const response = await send(token, "GET", "/api/session-proposal?muscles=glutes&limit=20");

    expect(response.status).toBe(200);

    const ids = ProposalSchema.parse(await response.json()).proposal.map(
      (entry) => entry.exercise.id,
    );

    expect(ids).not.toContain(GLOBAL_EXERCISE_ID);
    expect(ids).toContain("butt-lift-bridge");
  });
});
