import { describe, expect, it } from "vitest";

import { createTemplate, NOW, plansOf, sendAt, TemplateSchema } from "./template-flow";
import { runCron, runPlans, startRun } from "./program-run-flow";
import { applyOk, previewSeries } from "./series-flow";
import { datesOf, entryOf, planOn, statusById } from "./plan-edit-flow";
import { userToken } from "./training-flow";

const NEXT_WEEK = Date.UTC(2026, 11, 9, 12);
const WEEK = "2026-12-07";

async function routineWeek(prefix: string) {
  const token = await userToken(prefix);
  const template = await createTemplate(token, { weekdays: [1, 3, 5] });

  await runCron(NEXT_WEEK);

  const source = { kind: "routine", template_id: template.id } as const;

  return { token, template, source };
}

async function weekdaysOf(token: string, templateId: string): Promise<number[]> {
  const response = await sendAt(NOW, token, "GET", "/api/templates/" + templateId);
  const read = TemplateSchema.parse(await response.json());

  return [...read.weekdays];
}

describe("routine week filter", () => {
  it("reduces the list with a first skip and keeps the other days", async () => {
    const { token, template, source } = await routineWeek("pw-first");
    const monday = planOn(await plansOf(token), WEEK);

    const body = {
      source,
      change: { kind: "weekdays" as const, weekdays: [3, 5] },
      week_start: WEEK,
      skip_plan_ids: [String(monday?.id)],
    };

    const preview = await previewSeries(token, body);

    expect(entryOf(preview.entries, monday?.id)?.action).toBe("skip");
    expect(preview.entries.filter((entry) => entry.action === "move")).toEqual([]);

    await applyOk(token, { ...body, revision: preview.revision });

    const after = await plansOf(token);

    expect(statusById(after, monday?.id)).toBe("skipped");
    expect(planOn(after, "2026-12-09")).toBeDefined();
    expect(planOn(after, "2026-12-11")).toBeDefined();
    expect(await weekdaysOf(token, template.id)).toEqual([1, 3, 5]);
  });
});

describe("reduces the list with a middle skip and keeps Friday on Friday", () => {
  it("reduces the list with a middle skip and keeps Friday on Friday", async () => {
    const { token, source } = await routineWeek("pw-middle");
    const plans = await plansOf(token);
    const wednesday = planOn(plans, "2026-12-09");
    const friday = planOn(plans, "2026-12-11");

    const body = {
      source,
      change: { kind: "weekdays" as const, weekdays: [1, 5] },
      week_start: WEEK,
      skip_plan_ids: [String(wednesday?.id)],
    };

    const preview = await previewSeries(token, body);

    expect(entryOf(preview.entries, friday?.id)).toMatchObject({
      action: "keep",
      to_on: "2026-12-11",
    });
    expect(preview.conflicts).toEqual([]);

    await applyOk(token, { ...body, revision: preview.revision });

    const after = await plansOf(token);

    expect(statusById(after, wednesday?.id)).toBe("skipped");
    expect(planOn(after, "2026-12-11")).toBeDefined();
  });
});

describe("moves and skips in one same-length change", () => {
  it("moves and skips in one same-length change", async () => {
    const { token, source } = await routineWeek("pw-combined");
    const plans = await plansOf(token);
    const friday = planOn(plans, "2026-12-11");

    const body = {
      source,
      change: { kind: "weekdays" as const, weekdays: [2, 4, 6] },
      week_start: WEEK,
      skip_plan_ids: [String(friday?.id)],
    };

    const preview = await previewSeries(token, body);

    expect(entryOf(preview.entries, friday?.id)?.action).toBe("skip");
    expect(preview.entries.filter((entry) => entry.action === "move")).toHaveLength(2);

    await applyOk(token, { ...body, revision: preview.revision });

    const after = await plansOf(token);

    expect(statusById(after, friday?.id)).toBe("skipped");
    expect(planOn(after, "2026-12-08")).toBeDefined();
    expect(planOn(after, "2026-12-10")).toBeDefined();
  });
});

describe("week filter refusals", () => {});

describe("rejects a removed day without its skip", () => {
  it("rejects a removed day without its skip", async () => {
    const { token, source } = await routineWeek("pw-missing");

    const body = {
      source,
      change: { kind: "weekdays" as const, weekdays: [1, 5] },
      week_start: WEEK,
    };

    const response = await sendAt(
      NOW,
      token,
      "POST",
      "/api/plan-series/preview",
      JSON.stringify(body),
    );

    expect(response.status).toBe(400);
  });
});

describe("rejects an invalid skip and a permanent program frequency change", () => {
  it("rejects an invalid skip and a permanent program frequency change", async () => {
    const token = await userToken("pw-program");
    const run = await startRun(token, { weekdays: [1, 3, 5] });
    const source = { kind: "program", program_run_id: run.id } as const;

    const permanent = {
      source,
      change: { kind: "weekdays" as const, weekdays: [1, 5] },
    };

    const badSkip = {
      source,
      change: { kind: "weekdays" as const, weekdays: [1, 5] },
      week_start: "2026-11-30",
      skip_plan_ids: ["no-such-plan"],
    };

    expect(
      (await sendAt(NOW, token, "POST", "/api/plan-series/preview", JSON.stringify(permanent)))
        .status,
    ).toBe(400);
    expect(
      (await sendAt(NOW, token, "POST", "/api/plan-series/preview", JSON.stringify(badSkip)))
        .status,
    ).toBe(400);
  });
});

describe("program week filter", () => {});

describe("skips the middle session and keeps Friday on Friday", () => {
  it("skips the middle session and keeps Friday on Friday", async () => {
    const token = await userToken("pw-program-ok");
    const run = await startRun(token, { weekdays: [1, 3, 5] });
    const plans = await runPlans(token, run.id);
    const wednesday = planOn(plans, "2026-12-02");
    const friday = planOn(plans, "2026-12-04");
    const source = { kind: "program", program_run_id: run.id } as const;

    const body = {
      source,
      change: { kind: "weekdays" as const, weekdays: [1, 5] },
      week_start: "2026-11-30",
      skip_plan_ids: [String(wednesday?.id)],
    };

    const preview = await previewSeries(token, body);

    expect(entryOf(preview.entries, wednesday?.id)?.action).toBe("skip");
    expect(entryOf(preview.entries, friday?.id)).toMatchObject({
      action: "keep",
      to_on: "2026-12-04",
    });

    await applyOk(token, { ...body, revision: preview.revision });

    const after = await runPlans(token, run.id);

    expect(statusById(after, wednesday?.id)).toBe("skipped");
    expect(planOn(after, "2026-12-04")).toBeDefined();
    expect(planOn(after, "2026-12-05")).toBeUndefined();
  });
});

describe("week filter generators and revision", () => {});

describe("leaves future weeks alone, reruns without duplicates, and binds the scope", () => {
  it("leaves future weeks alone, reruns without duplicates, and binds the scope", async () => {
    const { token, source } = await routineWeek("pw-rerun");
    const monday = planOn(await plansOf(token), WEEK);

    const weekBody = {
      source,
      change: { kind: "weekdays" as const, weekdays: [3, 5] },
      week_start: WEEK,
      skip_plan_ids: [String(monday?.id)],
    };

    const week = await previewSeries(token, weekBody);

    const otherSkip = await previewSeries(token, {
      source,
      change: { kind: "weekdays", weekdays: [1, 5] },
      week_start: WEEK,
      skip_plan_ids: [String(planOn(await plansOf(token), "2026-12-09")?.id)],
    });

    const permanent = await previewSeries(token, {
      source,
      change: { kind: "weekdays", weekdays: [3, 5] },
    });

    expect(new Set([week.revision, otherSkip.revision, permanent.revision]).size).toBe(3);

    await applyOk(token, { ...weekBody, revision: week.revision });
    await runCron(NEXT_WEEK);
    await runCron(NEXT_WEEK);
    await runCron(Date.UTC(2026, 11, 16, 12));
    await runCron(Date.UTC(2026, 11, 16, 12));

    const after = await plansOf(token);
    const unique = new Set(datesOf(after));

    expect(unique.size).toBe(after.length);
    expect(planOn(after, "2026-12-14")).toBeDefined();
    expect(planOn(after, "2026-12-16")).toBeDefined();
    expect(planOn(after, "2026-12-18")).toBeDefined();
  });
});
