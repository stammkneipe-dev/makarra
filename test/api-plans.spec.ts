import { describe, expect, it } from "vitest";

import { rowCount } from "./auth-flow";
import { createPlan, planBody, PlanListSchema, PlanSchema, replayablePlanBody } from "./plan-flow";
import {
  createBike,
  createExercise,
  createStrength,
  DeletedSchema,
  failure,
  send,
  userToken,
} from "./training-flow";

const CONFLICT = { status: 409, code: "conflict" };
const VALIDATION = { status: 400, code: "validation" };
const NOT_FOUND = { status: 404, code: "not_found" };

describe("plan create and read", () => {
  it("creates a plan with defaulted rest and reads it back", async () => {
    const token = await userToken("pl-create");
    const created = await send(token, "POST", "/api/plans", planBody("2026-12-02"));

    expect(created.status).toBe(201);

    const plan = PlanSchema.parse(await created.json());

    expect(plan.status).toBe("planned");
    expect(plan.exercises[0]?.exercise_name).toBe("Barbell Squat");
    expect(plan.exercises[0]?.sets.map((set) => set.rest_seconds)).toEqual([120, 120, 180]);
    expect(plan.exercises[0]?.sets[2]?.weight_kg).toBeNull();

    const read = await send(token, "GET", "/api/plans/" + plan.id);

    expect(PlanSchema.parse(await read.json()).title).toBe("Oberkörper A");
  });

  it("lists plans oldest first inside an inclusive date range", async () => {
    const token = await userToken("pl-list");
    await createPlan(token, "2026-12-04");
    await createPlan(token, "2026-12-02");
    await createPlan(token, "2026-12-09");

    const response = await send(token, "GET", "/api/plans?from=2026-12-02&to=2026-12-04");

    expect(response.status).toBe(200);

    const { plans } = PlanListSchema.parse(await response.json());
    const dates: string[] = [];

    for (const plan of plans) dates.push(plan.planned_on);

    expect(dates).toEqual(["2026-12-02", "2026-12-04"]);
  });
});

describe("plan idempotency", () => {
  it("inserts once for a repeated client_request_id and marks the replay", async () => {
    const token = await userToken("pl-replay");
    const body = replayablePlanBody("2026-12-02", "coach-2026-12-02");
    const first = await send(token, "POST", "/api/plans", body);
    const replay = await send(token, "POST", "/api/plans", body);

    expect(first.status).toBe(201);
    expect(replay.status).toBe(200);
    expect(replay.headers.get("X-Idempotent-Replay")).toBe("true");

    const sql = "SELECT count(*) AS n FROM plans WHERE client_request_id = ?1";

    expect(await rowCount(sql, "coach-2026-12-02")).toBe(1);
  });
});

describe("plan refusals", () => {
  it("refuses a bike exercise, an unknown exercise, and an empty plan", async () => {
    const token = await userToken("pl-refuse");

    const bike = JSON.stringify({
      planned_on: "2026-12-02",
      title: "Rad",
      exercises: [{ exercise_id: "ergometer", sets: [{ reps: 1 }] }],
    });

    expect(await failure(token, "POST", "/api/plans", bike)).toEqual(CONFLICT);

    const unknown = JSON.stringify({
      planned_on: "2026-12-02",
      title: "Fremd",
      exercises: [{ exercise_id: "no-such-exercise", sets: [{ reps: 1 }] }],
    });

    expect(await failure(token, "POST", "/api/plans", unknown)).toEqual(NOT_FOUND);

    const empty = JSON.stringify({ planned_on: "2026-12-02", title: "Leer", exercises: [] });

    expect(await failure(token, "POST", "/api/plans", empty)).toEqual(VALIDATION);
  });
});

describe("plan ownership", () => {
  it("answers 409 when deleting an exercise a plan still uses", async () => {
    const token = await userToken("pl-used");
    const exercise = await createExercise(token);

    const body = JSON.stringify({
      planned_on: "2026-12-02",
      title: "Rücken",
      exercises: [{ exercise_id: exercise.id, sets: [{ reps: 10, weight_kg: 40 }] }],
    });

    expect((await send(token, "POST", "/api/plans", body)).status).toBe(201);
    expect(await failure(token, "DELETE", "/api/exercises/" + exercise.id)).toEqual(CONFLICT);
  });

  it("answers 404 to user B for every route on user A's plan", async () => {
    const owner = await userToken("pl-owner");
    const stranger = await userToken("pl-stranger");
    const plan = await createPlan(owner, "2026-12-02");
    const path = "/api/plans/" + plan.id;

    expect(await failure(stranger, "GET", path)).toEqual(NOT_FOUND);
    expect(await failure(stranger, "PATCH", path, JSON.stringify({ title: "x" }))).toEqual(
      NOT_FOUND,
    );
    expect(await failure(stranger, "DELETE", path)).toEqual(NOT_FOUND);
  });
});

describe("plan completion", () => {
  it("marks a plan done with the user's own strength session", async () => {
    const token = await userToken("pl-done");
    const plan = await createPlan(token, "2026-12-02");
    const session = await createStrength(token, "2026-12-02");
    const patch = JSON.stringify({ status: "done", session_id: session.id });
    const response = await send(token, "PATCH", "/api/plans/" + plan.id, patch);

    expect(response.status).toBe(200);
    expect(PlanSchema.parse(await response.json())).toMatchObject({
      status: "done",
      session_id: session.id,
    });
  });

  it("refuses a bike session and another user's session", async () => {
    const token = await userToken("pl-link");
    const other = await userToken("pl-link-other");
    const plan = await createPlan(token, "2026-12-02");
    const ride = await createBike(token, "2026-12-02");
    const foreign = await createStrength(other, "2026-12-02");
    const path = "/api/plans/" + plan.id;

    expect(await failure(token, "PATCH", path, JSON.stringify({ session_id: ride.id }))).toEqual(
      VALIDATION,
    );
    expect(await failure(token, "PATCH", path, JSON.stringify({ session_id: foreign.id }))).toEqual(
      VALIDATION,
    );
  });

  it("deletes a plan with its exercises and sets", async () => {
    const token = await userToken("pl-delete");
    const plan = await createPlan(token, "2026-12-02");
    const deleted = await send(token, "DELETE", "/api/plans/" + plan.id);

    expect(DeletedSchema.parse(await deleted.json()).id).toBe(plan.id);

    const sql = "SELECT count(*) AS n FROM plan_exercises WHERE plan_id = ?1";

    expect(await rowCount(sql, plan.id)).toBe(0);
  });
});
