import { describe, expect, it } from "vitest";

import { structured } from "./mcp-flow";
import { PlanSchema } from "./plan-flow";
import {
  BENCH,
  FIVE,
  logPair,
  numbersOf,
  PAIR,
  planJson,
  refusalPath,
  ROW,
  ROWER,
  SQUAT,
  target,
  templateJson,
} from "./superset-flow";
import { NOW, plansOf, sendAt, TemplateSchema } from "./template-flow";
import { send, userToken } from "./training-flow";

describe("supersets on sessions, plans, and templates", () => {
  it("stores and returns the group number", async () => {
    const token = await userToken("ss-store");
    const session = await logPair(token);
    const plan = await sendAt(NOW, token, "POST", "/api/plans", planJson(PAIR));
    const template = await sendAt(NOW, token, "POST", "/api/templates", templateJson(PAIR));

    expect(numbersOf(session.exercises)).toEqual([1, 1, null]);
    expect(numbersOf(PlanSchema.parse(await plan.json()).exercises)).toEqual([1, 1, null]);
    expect(numbersOf(TemplateSchema.parse(await template.json()).exercises)).toEqual([1, 1, null]);
  });
});

describe("supersets in copies", () => {
  it("copies groups into routine plans and templates from a session", async () => {
    const token = await userToken("ss-routine");

    await sendAt(NOW, token, "POST", "/api/templates", templateJson(PAIR, [4]));

    const [plan] = await plansOf(token);
    const session = await logPair(token);
    const body = JSON.stringify({ title: "Aus Training" });
    const copy = await send(token, "POST", "/api/sessions/" + session.id + "/template", body);

    expect(numbersOf(plan?.exercises)).toEqual([1, 1, null]);
    expect(numbersOf(TemplateSchema.parse(await copy.json()).exercises)).toEqual([1, 1, null]);
  });

  it("keeps groups when create_plan copies a template", async () => {
    const token = await userToken("ss-mcp");
    const created = await sendAt(NOW, token, "POST", "/api/templates", templateJson(PAIR));
    const template = TemplateSchema.parse(await created.json());
    const args = JSON.stringify({ planned_on: "2026-12-12", template_id: template.id });
    const plan = PlanSchema.parse(await structured(token, "create_plan", args));

    expect(numbersOf(plan.exercises)).toEqual([1, 1, null]);
  });
});

describe("superset rules", () => {
  it("refuses cardio in a superset", async () => {
    const token = await userToken("ss-cardio");
    const rower = { exercise_id: ROWER, superset: 2, sets: [{ duration_s: 300 }] };
    const body = planJson([target(SQUAT, 2), rower]);

    expect(await refusalPath(token, "POST", "/api/plans", body)).toEqual({
      status: 400,
      path: "exercises.1.superset",
    });
  });

  it("refuses five adjacent members", async () => {
    const token = await userToken("ss-five");

    expect(await refusalPath(token, "POST", "/api/templates", templateJson(FIVE))).toEqual({
      status: 400,
      path: "exercises.4.superset",
    });
  });

  it("allows a lone number and equal numbers apart", async () => {
    const token = await userToken("ss-lone");
    const body = planJson([target(BENCH, 1), target(SQUAT), target(ROW, 1)]);

    expect((await sendAt(NOW, token, "POST", "/api/plans", body)).status).toBe(201);
  });
});
