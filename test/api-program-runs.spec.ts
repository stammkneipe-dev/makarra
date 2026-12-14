import { describe, expect, it } from "vitest";
import { z } from "zod";

import { rowCount } from "./auth-flow";
import { RunSchema } from "./program-flow";
import {
  finishPlan,
  logSession,
  readRun,
  runPlans,
  slots,
  startBody,
  startRun,
} from "./program-run-flow";
import { NOW, sendAt } from "./template-flow";
import { userToken } from "./training-flow";

const ConflictSchema = z.object({
  error: z.object({
    code: z.literal("conflict"),
    details: z.object({ id: z.string(), reason: z.string() }),
  }),
});

// NOW is Wednesday 2026-12-02; Mon/Wed/Fri in the horizon are 02, 04, 07.
const MWF = [1, 3, 5];

describe("starting a program", () => {
  it("plans the next 7 days with numbers, alternating titles, and the program note", async () => {
    const token = await userToken("pr-start");

    const run = await startRun(token, {
      weekdays: MWF,
      start_weights: [{ exercise_id: "barbell-squat", weight_kg: 60 }],
    });

    expect(run).toMatchObject({ status: "active", sessions_done: 0, sessions_total: 24 });
    expect(run.next).toMatchObject({
      number: 1,
      week: 1,
      workout_title: "Ganzkörper A",
      planned_on: "2026-12-02",
    });

    const plans = await runPlans(token, run.id);

    expect(slots(plans)).toEqual([
      "2026-12-02 1 Ganzkörper A planned",
      "2026-12-04 2 Ganzkörper B planned",
      "2026-12-07 3 Ganzkörper A planned",
    ]);
    expect(plans[0]).toMatchObject({
      notes: "Trainingsplan",
      client_request_id: "program:" + run.id + ":2026-12-02",
    });
    expect(plans[0]?.exercises[0]?.sets).toHaveLength(3);
    expect(plans[0]?.exercises[0]?.sets[0]).toMatchObject({
      reps: 5,
      weight_kg: 60,
      rest_seconds: 180,
    });
  });
});

describe("one active run", () => {
  it("refuses a second start with active_run, and replace ends the old run", async () => {
    const token = await userToken("pr-replace");
    const first = await startRun(token, { weekdays: MWF });
    const again = await sendAt(NOW, token, "POST", "/api/program-runs", startBody({}));

    expect(again.status).toBe(409);
    expect(ConflictSchema.parse(await again.json()).error.details).toEqual({
      id: first.id,
      reason: "active_run",
    });

    const second = await startRun(token, { replace: true });

    expect((await readRun(token, first.id)).status).toBe("ended");
    expect(await runPlans(token, first.id)).toEqual([]);
    expect(second.status).toBe("active");
  });
});

describe("run replay and scope", () => {
  it("replays by client_request_id and hides runs from other users", async () => {
    const token = await userToken("pr-replay");
    const other = await userToken("pr-replay-other");
    const run = await startRun(token, { client_request_id: "r-1" });

    const replay = await sendAt(
      NOW,
      token,
      "POST",
      "/api/program-runs",
      startBody({ client_request_id: "r-1" }),
    );

    expect(replay.status).toBe(200);
    expect(RunSchema.parse(await replay.json()).id).toBe(run.id);
    expect((await sendAt(NOW, other, "GET", "/api/program-runs/" + run.id)).status).toBe(404);
    expect((await sendAt(NOW, other, "PATCH", "/api/program-runs/" + run.id, "{}")).status).toBe(
      404,
    );
  });
});

describe("counting a session", () => {
  it("counts a done plan once, raises weights in the open plans, and keeps plan ids", async () => {
    const token = await userToken("pr-count");

    const run = await startRun(token, {
      weekdays: MWF,
      start_weights: [{ exercise_id: "barbell-squat", weight_kg: 60 }],
    });

    const [today, friday, monday] = await runPlans(token, run.id);
    const sessionId = await logSession(token, "2026-12-02", ["barbell-squat"], 60);

    expect((await finishPlan(token, String(today?.id), sessionId)).status).toBe(200);
    expect((await finishPlan(token, String(today?.id), sessionId)).status).toBe(200);

    const after = await readRun(token, run.id);

    expect(after.sessions_done).toBe(1);
    expect(after.exercises[0]).toMatchObject({
      exercise_id: "barbell-squat",
      weight_kg: 65,
      last_lifted_kg: 60,
    });
    expect(
      await rowCount("SELECT count(*) AS n FROM program_run_sessions WHERE run_id = ?1", run.id),
    ).toBe(1);

    const plans = await runPlans(token, run.id);

    expect(plans).toMatchObject([{ id: today?.id }, { id: friday?.id }, { id: monday?.id }]);
    expect(plans[1]?.exercises[0]?.sets[0]?.weight_kg).toBe(65);
  });
});

describe("swapping an exercise out", () => {
  it("leaves a swapped-out exercise's progression alone", async () => {
    const token = await userToken("pr-swap");

    const run = await startRun(token, {
      weekdays: MWF,
      start_weights: [{ exercise_id: "barbell-squat", weight_kg: 60 }],
    });

    const [today] = await runPlans(token, run.id);

    const session = await sendAt(
      NOW,
      token,
      "POST",
      "/api/sessions",
      JSON.stringify({
        type: "strength",
        performed_on: "2026-12-02",
        exercises: [{ exercise_id: "barbell-squat", sets: [{ reps: 5, weight_kg: 60 }] }],
      }),
    );

    const sessionId = z.object({ id: z.string() }).parse(await session.json()).id;

    const patch = await sendAt(
      NOW,
      token,
      "PATCH",
      "/api/plans/" + String(today?.id),
      JSON.stringify({
        status: "done",
        session_id: sessionId,
        swapped_exercise_ids: ["barbell-squat"],
      }),
    );

    expect(patch.status).toBe(200);

    const after = await readRun(token, run.id);

    expect(after.sessions_done).toBe(1);
    expect(after.exercises[0]).toMatchObject({
      exercise_id: "barbell-squat",
      weight_kg: 60,
      last_lifted_kg: null,
      fail_streak: 0,
    });
  });
});

describe("counting edge cases", () => {
  it("counts a PATCH body of an old app (status only) without progression", async () => {
    const token = await userToken("pr-old-app");
    const run = await startRun(token, { weekdays: MWF });
    const [today] = await runPlans(token, run.id);

    const old = await sendAt(
      NOW,
      token,
      "PATCH",
      "/api/plans/" + String(today?.id),
      JSON.stringify({ status: "done" }),
    );

    expect(old.status).toBe(200);
    expect((await readRun(token, run.id)).sessions_done).toBe(1);
  });

  it("does not count a skipped plan; its number moves to the next plan", async () => {
    const token = await userToken("pr-skip");
    const run = await startRun(token, { weekdays: MWF });
    const [today] = await runPlans(token, run.id);
    const skip = JSON.stringify({ status: "skipped" });

    await sendAt(NOW, token, "PATCH", "/api/plans/" + String(today?.id), skip);

    expect((await readRun(token, run.id)).sessions_done).toBe(0);
    expect(slots(await runPlans(token, run.id))).toEqual([
      "2026-12-02 1 Ganzkörper A skipped",
      "2026-12-04 1 Ganzkörper A planned",
      "2026-12-07 2 Ganzkörper B planned",
    ]);
  });
});
