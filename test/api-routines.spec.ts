import {
  createExecutionContext,
  createScheduledController,
  waitOnExecutionContext,
} from "cloudflare:test";
import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

import worker from "../src/index";
import { rowCount } from "./auth-flow";
import { createTemplate, NOW, planDates, plansOf, sendAt } from "./template-flow";
import { createStrength, send, userToken } from "./training-flow";

async function runCron(scheduledTime: number): Promise<void> {
  const context = createExecutionContext();

  await worker.scheduled(
    createScheduledController({ scheduledTime, cron: "0 3 * * *" }),
    env,
    context,
  );
  await waitOnExecutionContext(context);
}

describe("routine generation from the API", () => {
  it("plans the next 7 days as soon as weekdays are set", async () => {
    const token = await userToken("rt-create");
    const template = await createTemplate(token, { weekdays: [1, 4] });

    // Wednesday 2026-12-02: Thursday 03 and Monday 07 fall in the horizon.
    expect(await planDates(token)).toEqual(["2026-12-03", "2026-12-07"]);

    const [plan] = await plansOf(token);

    expect(plan).toMatchObject({
      client_request_id: "routine:" + template.id + ":2026-12-03",
      title: "Beine",
      notes: "Routine",
      status: "planned",
    });
  });

  it("plans when a patch adds weekdays, and not for a template without them", async () => {
    const token = await userToken("rt-patch");
    const template = await createTemplate(token, {});

    expect(await planDates(token)).toEqual([]);

    const patch = JSON.stringify({ weekdays: [3] });

    expect((await sendAt(NOW, token, "PATCH", "/api/templates/" + template.id, patch)).status).toBe(
      200,
    );
    expect(await planDates(token)).toEqual(["2026-12-02"]);
  });

  it("does nothing for a paused routine until it resumes", async () => {
    const token = await userToken("rt-paused");
    const template = await createTemplate(token, { weekdays: [5], paused: true });

    await runCron(NOW);

    expect(await planDates(token)).toEqual([]);

    const resume = JSON.stringify({ paused: false });
    await sendAt(NOW, token, "PATCH", "/api/templates/" + template.id, resume);

    expect(await planDates(token)).toEqual(["2026-12-04"]);
  });
});

describe("routine generation runs", () => {
  it("creates nothing twice on a second run", async () => {
    const token = await userToken("rt-twice");
    const template = await createTemplate(token, { weekdays: [1, 2, 3, 4, 5, 6, 7] });

    await runCron(NOW);
    await runCron(NOW);

    expect(await planDates(token)).toHaveLength(7);
    expect(
      await rowCount("SELECT count(*) AS n FROM routine_runs WHERE template_id = ?1", template.id),
    ).toBe(7);
  });

  it("does not bring back a deleted plan", async () => {
    const token = await userToken("rt-deleted");
    await createTemplate(token, { weekdays: [4] });

    const [plan] = await plansOf(token);
    const path = "/api/plans/" + String(plan?.id);

    expect((await send(token, "DELETE", path)).status).toBe(200);

    await runCron(NOW);

    expect(await planDates(token)).toEqual([]);
  });
});

describe("routine weekdays and scope", () => {
  it("maps weekdays in Berlin across the week boundary", async () => {
    const token = await userToken("rt-boundary");
    const template = await createTemplate(token, { weekdays: [1, 7], paused: true });
    const resume = JSON.stringify({ paused: false });

    // Sunday 2026-12-06, 23:30 UTC is already Monday 2026-12-07 in Berlin.
    const lateSunday = Date.UTC(2026, 11, 6, 23, 30);
    await sendAt(lateSunday, token, "PATCH", "/api/templates/" + template.id, resume);

    expect(await planDates(token)).toEqual(["2026-12-07", "2026-12-13"]);
  });

  it("keeps other users' routines and plans apart", async () => {
    const first = await userToken("rt-iso-a");
    const second = await userToken("rt-iso-b");
    await createTemplate(first, { weekdays: [4] });

    await runCron(NOW);

    expect(await planDates(second)).toEqual([]);
    expect(await planDates(first)).toEqual(["2026-12-03"]);
  });

  it("rolls the horizon forward on a later cron run", async () => {
    const token = await userToken("rt-later");
    await createTemplate(token, { weekdays: [4] });

    // Thursday 2026-12-10, 03:00 UTC: the next Thursday is in the new horizon.
    await runCron(Date.UTC(2026, 11, 10, 3));

    expect(await planDates(token)).toEqual(["2026-12-03", "2026-12-10"]);
  });
});

describe("routine weights", () => {
  it("progressive takes the heaviest weight of the last session with the template reps", async () => {
    const token = await userToken("rt-progressive");

    // Sets of 8 × 60 and 6 × 70: the heaviest is 70.
    await createStrength(token, "2026-11-30");
    await createTemplate(token, { weekdays: [4] });

    const [plan] = await plansOf(token);

    expect(plan?.exercises[0]?.sets).toMatchObject([
      { reps: 8, weight_kg: 70 },
      { reps: 8, weight_kg: 70 },
    ]);
  });

  it("progressive keeps the template weight without history; fixed always keeps it", async () => {
    const fresh = await userToken("rt-fresh");
    await createTemplate(fresh, { weekdays: [4] });

    const [freshPlan] = await plansOf(fresh);

    expect(freshPlan?.exercises[0]?.sets.map((set) => set.weight_kg)).toEqual([50, 50]);

    const fixed = await userToken("rt-fixed");
    await createStrength(fixed, "2026-11-30");
    await createTemplate(fixed, { weekdays: [4], weights: "fixed" });

    const [fixedPlan] = await plansOf(fixed);

    expect(fixedPlan?.exercises[0]?.sets.map((set) => set.weight_kg)).toEqual([50, 50]);
  });
});
