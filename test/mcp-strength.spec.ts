import { describe, expect, it } from "vitest";

import { rowCount } from "./auth-flow";
import { ROWING } from "./cardio-flow";
import { callTool, structured, toolErrorCode } from "./mcp-flow";
import { createPlan, PlanSchema } from "./plan-flow";
import { readRun, runPlans, startRun } from "./program-run-flow";
import { GLOBAL_EXERCISE_ID, send, StrengthSchema, userToken } from "./training-flow";

type FirstPlan = Readonly<{ id: string; planned_on: string }>;

/** The first plan the started run scheduled; a run without one is a broken fixture. */
function firstPlan(plans: readonly FirstPlan[]): FirstPlan {
  const plan = plans[0];

  if (plan === undefined) throw new Error("The started run scheduled no plan.");

  return plan;
}

const ONE_SQUAT = [{ exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 5, weight_kg: 60 }] }];

describe("mcp log_strength_session", () => {
  it("logs the sets and replays a request id", async () => {
    const token = await userToken("mcp-strength");

    const args = JSON.stringify({
      performed_on: "2026-11-22",
      exercises: [
        {
          exercise_id: GLOBAL_EXERCISE_ID,
          sets: [
            { reps: 8, weight_kg: 60 },
            { reps: 6, weight_kg: 70 },
          ],
        },
      ],
      client_request_id: "agent-strength",
    });

    const logged = await callTool(token, "log_strength_session", args);
    const session = StrengthSchema.parse(logged.structuredContent);

    expect(logged.content[0]?.text).toBe(
      "Logged a strength session on 2026-11-22 with 1 exercise.",
    );
    expect(session.exercises[0]?.sets.map((set) => set.weight_kg)).toEqual([60, 70]);

    const replay = await callTool(token, "log_strength_session", args);
    const sql = "SELECT count(*) AS n FROM sessions_data WHERE client_request_id = ?1";

    expect(replay.content[0]?.text).toBe("Strength session already logged.");
    expect(await rowCount(sql, "agent-strength")).toBe(1);
  });

  it("refuses an unknown exercise id like POST /api/sessions", async () => {
    const token = await userToken("mcp-strength-unknown");

    const args = JSON.stringify({
      performed_on: "2026-11-23",
      exercises: [{ exercise_id: "nope", sets: [{ reps: 5, weight_kg: 10 }] }],
    });

    expect(await toolErrorCode(token, "log_strength_session", args)).toBe("not_found");
  });
});

describe("mcp log_strength_session kinds", () => {
  it("logs a time exercise and a cardio exercise", async () => {
    const token = await userToken("mcp-strength-kinds");

    const args = JSON.stringify({
      performed_on: "2026-11-24",
      exercises: [
        { exercise_id: "plank", sets: [{ duration_s: 60 }] },
        { exercise_id: ROWING, sets: [{ duration_s: 300, level: 3 }] },
      ],
    });

    const session = StrengthSchema.parse(await structured(token, "log_strength_session", args));

    expect(session.exercises[0]?.sets[0]).toMatchObject({ reps: 1, duration_s: 60 });
    expect(session.exercises[1]?.sets[0]).toMatchObject({
      reps: 1,
      weight_kg: 0,
      duration_s: 300,
      level: 3,
    });
  });
});

describe("mcp log_strength_session plan", () => {
  it("marks a plan done and counts the program run once", async () => {
    const token = await userToken("mcp-strength-plan");
    const run = await startRun(token, { weekdays: [1, 3, 5] });
    const plan = firstPlan(await runPlans(token, run.id));

    const args = JSON.stringify({
      performed_on: plan.planned_on,
      exercises: ONE_SQUAT,
      plan_id: plan.id,
      client_request_id: "agent-strength-plan",
    });

    const session = StrengthSchema.parse(await structured(token, "log_strength_session", args));
    const done = PlanSchema.parse(await (await send(token, "GET", "/api/plans/" + plan.id)).json());

    expect(done.status).toBe("done");
    expect(done.session_id).toBe(session.id);
    expect((await readRun(token, run.id)).sessions_done).toBe(1);

    await callTool(token, "log_strength_session", args);
    expect((await readRun(token, run.id)).sessions_done).toBe(1);
  });
});

describe("mcp log_strength_session foreign plan", () => {
  it("refuses another user's plan and logs nothing", async () => {
    const owner = await userToken("mcp-strength-plan-a");
    const other = await userToken("mcp-strength-plan-b");
    const plan = await createPlan(owner, "2026-12-15");

    const args = JSON.stringify({
      performed_on: "2026-12-15",
      exercises: ONE_SQUAT,
      plan_id: plan.id,
      client_request_id: "agent-strength-foreign",
    });

    expect(await toolErrorCode(other, "log_strength_session", args)).toBe("not_found");
    expect(
      await rowCount(
        "SELECT count(*) AS n FROM sessions_data WHERE client_request_id = ?1",
        "agent-strength-foreign",
      ),
    ).toBe(0);

    const still = PlanSchema.parse(
      await (await send(owner, "GET", "/api/plans/" + plan.id)).json(),
    );

    expect(still.status).toBe("planned");
  });
});
