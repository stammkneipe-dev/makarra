import { describe, expect, it } from "vitest";

import { createTemplate, NOW, plansOf, sendAt, TemplateSchema } from "./template-flow";
import { runCron } from "./program-run-flow";
import type { SeriesBody } from "./series-flow";
import { applyOk, applySeries, ConflictReasonSchema, previewSeries, reasonOf } from "./series-flow";
import { GLOBAL_EXERCISE_ID, createExercise, userToken } from "./training-flow";
import {
  datesOf,
  entryFrom,
  entryOf,
  entryPairs,
  planById,
  planOn,
  statusById,
  uniqueDates,
} from "./plan-edit-flow";

const NEXT_WEEK = Date.UTC(2026, 11, 9, 12);

type SeriesSource = SeriesBody["source"];

type SeriesExtra = {
  readonly week_start?: string;
  readonly skip_plan_ids?: readonly string[];
};

async function templateOf(token: string, id: string) {
  return TemplateSchema.parse(
    await (await sendAt(NOW, token, "GET", "/api/templates/" + id)).json(),
  );
}

function previewWeekdays(
  token: string,
  source: SeriesSource,
  weekdays: readonly number[],
  extra: SeriesExtra = {},
) {
  return previewSeries(token, { source, change: { kind: "weekdays", weekdays }, ...extra });
}

function applyWeekdays(
  token: string,
  source: SeriesSource,
  weekdays: readonly number[],
  revision: string,
  extra: SeriesExtra = {},
) {
  return applyOk(token, {
    source,
    change: { kind: "weekdays", weekdays },
    revision,
    ...extra,
  });
}

describe("permanent weekday changes", () => {
  it("moves untouched units and rewrites the source", async () => {
    const token = await userToken("ps-weekday");
    const template = await createTemplate(token, { weekdays: [3] });

    await runCron(NEXT_WEEK);

    const source = { kind: "routine", template_id: template.id } as const;
    const first = await previewWeekdays(token, source, [4]);

    expect(entryPairs(first.entries)).toEqual([
      "2026-12-02->2026-12-02 keep",
      "2026-12-09->2026-12-10 move",
    ]);

    await applyWeekdays(token, source, [4], first.revision);

    expect((await templateOf(token, template.id)).weekdays).toEqual([4]);
  });
});

describe("maps a second change from the rewritten origin and never duplicates", () => {
  it("maps a second change from the rewritten origin and never duplicates", async () => {
    const token = await userToken("ps-weekday-two");
    const template = await createTemplate(token, { weekdays: [3] });

    await runCron(NEXT_WEEK);

    const source = { kind: "routine", template_id: template.id } as const;
    const first = await previewWeekdays(token, source, [4]);

    await applyWeekdays(token, source, [4], first.revision);

    const second = await previewWeekdays(token, source, [5]);

    expect(entryFrom(second.entries, "2026-12-10")).toMatchObject({
      to_on: "2026-12-11",
      action: "move",
    });

    await applyWeekdays(token, source, [5], second.revision);
    await runCron(NOW);
    await runCron(NOW);
    await runCron(NEXT_WEEK);
    await runCron(NEXT_WEEK);

    const plans = await plansOf(token);

    expect(uniqueDates(plans)).toEqual(datesOf(plans).toSorted());
    expect(datesOf(plans).filter((day) => day >= "2026-12-09")).toEqual(["2026-12-11"]);
  });
});

describe("refuses conflicts and an outdated preview without writing", () => {
  it("refuses conflicts and an outdated preview without writing", async () => {
    const token = await userToken("ps-conflict");
    const template = await createTemplate(token, { weekdays: [3, 5] });
    const source = { kind: "routine", template_id: template.id } as const;
    const conflict = await previewWeekdays(token, source, [3]);

    expect(conflict.conflicts.length).toBeGreaterThan(0);

    const refused = await applySeries(token, {
      source,
      change: { kind: "weekdays", weekdays: [3] },
      revision: conflict.revision,
    });

    expect(refused.status).toBe(409);
    expect(reasonOf(ConflictReasonSchema.parse(await refused.json()))).toBe("series_conflict");

    const stale = await previewWeekdays(token, source, [2]);

    await sendAt(
      NOW,
      token,
      "PATCH",
      "/api/templates/" + template.id,
      JSON.stringify({ title: "Neu" }),
    );

    const outdated = await applySeries(token, {
      source,
      change: { kind: "weekdays", weekdays: [2] },
      revision: stale.revision,
    });

    expect(outdated.status).toBe(409);
    expect(reasonOf(ConflictReasonSchema.parse(await outdated.json()))).toBe("stale_preview");
    expect((await templateOf(token, template.id)).weekdays).toEqual([3, 5]);
  });
});

describe("skips explicitly to reduce the frequency once", () => {
  it("skips explicitly to reduce the frequency once", async () => {
    const token = await userToken("ps-skip");
    const template = await createTemplate(token, { weekdays: [3, 5] });
    const friday = planOn(await plansOf(token), "2026-12-04");
    const source = { kind: "routine", template_id: template.id } as const;
    const skip_plan_ids = [String(friday?.id)];
    const preview = await previewWeekdays(token, source, [3], { skip_plan_ids });

    expect(preview.conflicts).toEqual([]);
    expect(preview.summary.skip).toBe(1);

    await applyWeekdays(token, source, [3], preview.revision, { skip_plan_ids });

    expect(statusById(await plansOf(token), friday?.id)).toBe("skipped");
  });
});

describe("week-scoped changes", () => {});

describe("changes only that week and leaves the template and other weeks alone", () => {
  it("changes only that week and leaves the template and other weeks alone", async () => {
    const token = await userToken("ps-week");
    const template = await createTemplate(token, { weekdays: [3] });

    await runCron(NEXT_WEEK);

    const source = { kind: "routine", template_id: template.id } as const;
    const week = { week_start: "2026-11-30" } as const;
    const preview = await previewWeekdays(token, source, [4], week);

    expect(entryPairs(preview.entries)).toEqual(["2026-12-02->2026-12-03 move"]);

    const permanent = await previewWeekdays(token, source, [4]);

    const wrongScope = await applySeries(token, {
      source,
      change: { kind: "weekdays", weekdays: [4] },
      ...week,
      revision: permanent.revision,
    });

    expect(wrongScope.status).toBe(409);

    await applyWeekdays(token, source, [4], preview.revision, week);

    expect((await templateOf(token, template.id)).weekdays).toEqual([3]);
    expect(datesOf(await plansOf(token))).toEqual(["2026-12-03", "2026-12-09"]);

    const past = await applySeries(token, {
      source,
      change: { kind: "weekdays", weekdays: [4] },
      week_start: "2026-11-23",
      revision: preview.revision,
    });

    expect(past.status).toBe(400);
  });
});

describe("applies exercise changes only to the chosen week", () => {
  it("applies exercise changes only to the chosen week", async () => {
    const token = await userToken("ps-week-ex");
    const template = await createTemplate(token, { weekdays: [3, 5] });
    const own = await createExercise(token);

    await runCron(NEXT_WEEK);

    const plans = await plansOf(token);
    const today = planOn(plans, "2026-12-02");
    const friday = planOn(plans, "2026-12-04");
    const nextWeek = planOn(plans, "2026-12-09");
    const exercises = [{ exercise_id: own.id, sets: [{ reps: 6, weight_kg: 20 }] }];
    const source = { kind: "routine", template_id: template.id } as const;

    const body = {
      source,
      change: { kind: "exercises", plan_id: String(today?.id), exercises },
      week_start: "2026-11-30",
    } as const;

    const preview = await previewSeries(token, body);

    expect(entryOf(preview.entries, friday?.id)?.action).toBe("edit");
    expect(entryOf(preview.entries, nextWeek?.id)).toBeUndefined();

    await applyOk(token, { ...body, revision: preview.revision });

    expect(planById(await plansOf(token), friday?.id)).toBeDefined();
    expect((await templateOf(token, template.id)).exercises[0]?.exercise_id).toBe(
      GLOBAL_EXERCISE_ID,
    );
  });
});

describe("series ownership", () => {});

describe("answers 404 for another account's source", () => {
  it("answers 404 for another account's source", async () => {
    const owner = await userToken("ps-owner");
    const stranger = await userToken("ps-stranger");
    const template = await createTemplate(owner, { weekdays: [3] });

    const preview = await sendAt(
      NOW,
      stranger,
      "POST",
      "/api/plan-series/preview",
      JSON.stringify({
        source: { kind: "routine", template_id: template.id },
        change: { kind: "weekdays", weekdays: [4] },
      }),
    );

    expect(preview.status).toBe(404);
  });
});

describe("a target before today", () => {
  it("is kept in a week change and in a permanent change to today", async () => {
    const token = await userToken("ps-past-target");
    const template = await createTemplate(token, { weekdays: [5] });
    const source = { kind: "routine", template_id: template.id } as const;

    const week = await previewWeekdays(token, source, [1], { week_start: "2026-11-30" });

    expect(entryFrom(week.entries, "2026-12-04")).toMatchObject({
      action: "keep",
      reason: "past",
      to_on: "2026-12-04",
    });

    const permanent = await previewWeekdays(token, source, [3]);

    expect(entryFrom(permanent.entries, "2026-12-04")).toMatchObject({
      action: "keep",
      reason: "today",
      to_on: "2026-12-04",
    });
  });
});
