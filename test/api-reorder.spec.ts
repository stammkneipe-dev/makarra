import { describe, expect, it } from "vitest";
import { z } from "zod";

import { PlanSchema } from "./plan-flow";
import {
  BENCH,
  entryAt,
  logPair,
  numbersOf,
  PAIR,
  planJson,
  refusalPath,
  ROW,
  sessionJson,
  SQUAT,
  target,
  templateJson,
} from "./superset-flow";
import { NOW, sendAt, TemplateSchema } from "./template-flow";
import { send, StrengthSchema, userToken } from "./training-flow";

type Entry = Readonly<{
  id: string;
  exercise_id: string;
  position?: number;
  sets?: readonly Readonly<{ id: string }>[];
}>;

function idsOf(exercises: readonly Entry[]): string[] {
  return exercises.map((exercise) => exercise.exercise_id);
}

function positionsOf(exercises: readonly Entry[]): (number | undefined)[] {
  return exercises.map((exercise) => exercise.position);
}

function setIdsOf(exercises: readonly (Entry | undefined)[]): (string[] | undefined)[] {
  return exercises.map((exercise) => exercise?.sets?.map((set) => set.id));
}

/** Squat first, then the bench/row superset: the order a reorder in the app sends. */
const SQUAT_FIRST = [target(SQUAT, null), target(BENCH, 1), target(ROW, 1)];

function reorder(
  token: string,
  sessionId: string,
  order: readonly object[],
): ReturnType<typeof send> {
  const body = JSON.stringify({ exercise_order: order });

  return send(token, "PATCH", "/api/sessions/" + sessionId, body);
}

describe("exercise order of new bodies", () => {
  it("stores a session in array order", async () => {
    const token = await userToken("order-session");
    const created = await send(token, "POST", "/api/sessions", sessionJson(SQUAT_FIRST));
    const session = StrengthSchema.parse(await created.json());

    expect(idsOf(session.exercises)).toEqual([SQUAT, BENCH, ROW]);
    expect(numbersOf(session.exercises)).toEqual([null, 1, 1]);
  });

  it("stores a plan in array order", async () => {
    const token = await userToken("order-plan");
    const created = await sendAt(NOW, token, "POST", "/api/plans", planJson(SQUAT_FIRST));
    const plan = PlanSchema.parse(await created.json());

    expect(idsOf(plan.exercises)).toEqual([SQUAT, BENCH, ROW]);
    expect(numbersOf(plan.exercises)).toEqual([null, 1, 1]);
  });

  it("replaces a template in the new order", async () => {
    const token = await userToken("order-template");
    const created = await sendAt(NOW, token, "POST", "/api/templates", templateJson(PAIR));
    const template = TemplateSchema.parse(await created.json());
    const body = JSON.stringify({ exercises: SQUAT_FIRST });
    const patched = await sendAt(NOW, token, "PATCH", "/api/templates/" + template.id, body);
    const updated = TemplateSchema.parse(await patched.json());

    expect(idsOf(updated.exercises)).toEqual([SQUAT, BENCH, ROW]);
    expect(numbersOf(updated.exercises)).toEqual([null, 1, 1]);
  });

  it("lets an old app reorder a template without the new keys; groups follow their exercise", async () => {
    const token = await userToken("order-template-old");
    const created = await sendAt(NOW, token, "POST", "/api/templates", templateJson(PAIR));
    const template = TemplateSchema.parse(await created.json());

    const oldAppExercises = [SQUAT, BENCH, ROW].map((id) => ({
      exercise_id: id,
      sets: [{ reps: 8 }],
    }));

    const body = JSON.stringify({ exercises: oldAppExercises });
    const patched = await sendAt(NOW, token, "PATCH", "/api/templates/" + template.id, body);
    const updated = TemplateSchema.parse(await patched.json());

    expect(idsOf(updated.exercises)).toEqual([SQUAT, BENCH, ROW]);
    expect(numbersOf(updated.exercises)).toEqual([null, 1, 1]);
  });
});

describe("exercise_order on PATCH /api/sessions/:id", () => {
  it("moves the superset behind the squat and renumbers positions from 1", async () => {
    const token = await userToken("order-patch");
    const session = await logPair(token);
    const order = [2, 0, 1].map((index) => ({ id: entryAt(session, index) }));
    const patched = await reorder(token, session.id, order);
    const updated = StrengthSchema.parse(await patched.json());

    expect(patched.status).toBe(200);
    expect(idsOf(updated.exercises)).toEqual([SQUAT, BENCH, ROW]);
    expect(positionsOf(updated.exercises)).toEqual([1, 2, 3]);
    expect(numbersOf(updated.exercises)).toEqual([null, 1, 1]);
    expect(updated.updated_at).not.toBe(session.updated_at);
  });

  it("keeps the sets of each entry", async () => {
    const token = await userToken("order-sets");
    const session = await logPair(token);
    const order = [2, 0, 1].map((index) => ({ id: entryAt(session, index) }));
    const updated = StrengthSchema.parse(await (await reorder(token, session.id, order)).json());

    expect(setIdsOf(updated.exercises)).toEqual(
      setIdsOf([2, 0, 1].map((index) => session.exercises[index])),
    );
  });

  it("writes the superset numbers it is given", async () => {
    const token = await userToken("order-numbers");
    const session = await logPair(token);

    const order = [
      { id: entryAt(session, 0), superset: null },
      { id: entryAt(session, 2), superset: 2 },
      { id: entryAt(session, 1), superset: 2 },
    ];

    const updated = StrengthSchema.parse(await (await reorder(token, session.id, order)).json());

    expect(idsOf(updated.exercises)).toEqual([BENCH, SQUAT, ROW]);
    expect(numbersOf(updated.exercises)).toEqual([null, 2, 2]);
  });
});

describe("exercise_order refusals", () => {
  it("refuses a missing entry", async () => {
    const token = await userToken("order-missing");
    const session = await logPair(token);
    const body = JSON.stringify({ exercise_order: [{ id: entryAt(session, 0) }] });

    expect(await refusalPath(token, "PATCH", "/api/sessions/" + session.id, body)).toEqual({
      status: 400,
      path: "exercise_order",
    });
  });

  it("refuses an entry twice or of another session", async () => {
    const token = await userToken("order-twice");
    const session = await logPair(token);
    const other = await logPair(token);
    const twice = [0, 0, 1].map((index) => ({ id: entryAt(session, index) }));
    const foreign = [{ id: entryAt(other, 0) }, { id: entryAt(session, 1) }];
    const path = "/api/sessions/" + session.id;

    expect(
      await refusalPath(token, "PATCH", path, JSON.stringify({ exercise_order: twice })),
    ).toEqual({ status: 400, path: "exercise_order.1.id" });
    expect(
      await refusalPath(token, "PATCH", path, JSON.stringify({ exercise_order: foreign })),
    ).toEqual({ status: 400, path: "exercise_order.0.id" });
  });

  it("refuses a superset that would grow past four, and leaves the order as it was", async () => {
    const token = await userToken("order-five");
    const five = [...[BENCH, ROW, BENCH, ROW].map((id) => target(id, 1)), target(SQUAT, 2)];
    const created = await send(token, "POST", "/api/sessions", sessionJson(five));
    const session = StrengthSchema.parse(await created.json());
    const order = [0, 1, 2, 3, 4].map((index) => ({ id: entryAt(session, index), superset: 1 }));
    const path = "/api/sessions/" + session.id;

    expect(
      await refusalPath(token, "PATCH", path, JSON.stringify({ exercise_order: order })),
    ).toEqual({ status: 400, path: "exercises.4.superset" });

    const read = StrengthSchema.parse(await (await send(token, "GET", path)).json());

    expect(numbersOf(read.exercises)).toEqual([1, 1, 1, 1, 2]);
  });
});

describe("exercise_order and old apps", () => {
  it("leaves the order alone for an old app that patches only the notes", async () => {
    const token = await userToken("order-old-notes");
    const session = await logPair(token);
    const patched = await send(token, "PATCH", "/api/sessions/" + session.id, '{"notes":"Gut"}');
    const updated = StrengthSchema.parse(await patched.json());

    expect(updated.notes).toBe("Gut");
    expect(idsOf(updated.exercises)).toEqual([BENCH, ROW, SQUAT]);
    expect(numbersOf(updated.exercises)).toEqual([1, 1, null]);
  });

  it("refuses an order on a bike session", async () => {
    const token = await userToken("order-bike");
    const ride = JSON.stringify({ type: "bike", performed_on: "2026-12-01", duration_min: 30 });
    const created = await send(token, "POST", "/api/sessions", ride);
    const id = z.object({ id: z.string() }).parse(await created.json()).id;
    const body = JSON.stringify({ exercise_order: [{ id: "x" }] });

    expect(await refusalPath(token, "PATCH", "/api/sessions/" + id, body)).toEqual({
      status: 400,
      path: "exercise_order",
    });
  });
});
