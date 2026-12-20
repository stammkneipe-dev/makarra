import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";

import { NOW, plansOf, sendAt, TemplateSchema } from "./template-flow";
import { datesOf, exerciseById, planOn, startedById } from "./plan-edit-flow";
import { exerciseBatch, setup, weekdayBatch, weekdaysOf } from "./series-guard-flow";
import { GLOBAL_EXERCISE_ID } from "./training-flow";

describe("series apply guard on a start", () => {
  it("rolls the source and the moved plan back", async () => {
    const data = await setup("ps-guard");
    const moving = planOn(data.plans, "2026-12-09");

    await sendAt(NOW, data.token, "POST", "/api/plans/" + String(moving?.id) + "/start", "{}");

    const statements = weekdayBatch(
      data.source,
      data.plans,
      data.handled,
      data.userId,
      new Date(NOW + 1000).toISOString(),
    );

    await expect(env.DB.batch(statements)).rejects.toThrow(/NOT NULL/u);

    const after = await plansOf(data.token);

    expect(datesOf(after)).toEqual(["2026-12-02", "2026-12-09"]);
    expect(startedById(after, moving?.id)).not.toBeNull();
    expect(await weekdaysOf(data.token, data.template.id)).toEqual([3]);
  });
});

describe("series apply guard on an exercise edit", () => {
  it("rolls the template and the edited plan back when the row started", async () => {
    const data = await setup("ps-guard-ex", [3, 5]);
    const affected = planOn(data.plans, "2026-12-04");

    await sendAt(NOW, data.token, "POST", "/api/plans/" + String(affected?.id) + "/start", "{}");

    const statements = await exerciseBatch(
      data.source,
      data.plans,
      data.handled,
      data.userId,
      new Date(NOW + 1000).toISOString(),
    );

    await expect(env.DB.batch(statements)).rejects.toThrow(/NOT NULL/u);

    const after = await plansOf(data.token);
    const templateRead = await sendAt(NOW, data.token, "GET", "/api/templates/" + data.template.id);

    expect(exerciseById(after, affected?.id)).toBe(GLOBAL_EXERCISE_ID);
    expect(TemplateSchema.parse(await templateRead.json()).exercises[0]?.exercise_id).toBe(
      GLOBAL_EXERCISE_ID,
    );
  });
});
