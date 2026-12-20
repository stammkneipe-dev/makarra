import { describe, expect, it } from "vitest";

import { PlanSchema, planBody } from "./plan-flow";
import { createTemplate, NOW, plansOf, sendAt } from "./template-flow";
import { runCron } from "./program-run-flow";
import { GLOBAL_EXERCISE_ID, send, userToken } from "./training-flow";
import { ConflictReasonSchema } from "./series-flow";
import { datesOf, planById, planOn } from "./plan-edit-flow";

async function planAt(token: string, date: string) {
  const response = await sendAt(NOW, token, "POST", "/api/plans", planBody(date));

  return PlanSchema.parse(await response.json());
}

function reasonOf(body: {
  readonly error: { readonly details?: { readonly reason?: string } };
}): string {
  return body.error.details?.reason ?? "";
}

type PatchBody = {
  readonly planned_on?: string;
  readonly title?: string;
  readonly exercises?: readonly {
    readonly exercise_id: string;
    readonly sets: readonly { readonly reps: number }[];
  }[];
  readonly expected_updated_at?: string;
};

function patch(token: string, path: string, body: PatchBody): Promise<Response> {
  return sendAt(NOW, token, "PATCH", path, JSON.stringify(body));
}

describe("plan start and cancel", () => {
  it("starts once and protects the unit from move, edit and delete", async () => {
    const token = await userToken("pe-start");
    const plan = await planAt(token, "2026-12-02");
    const path = "/api/plans/" + plan.id;

    const started = await sendAt(NOW, token, "POST", path + "/start", "{}");

    expect(PlanSchema.parse(await started.json()).started_at).not.toBeNull();
    expect(
      (await sendAt(NOW, token, "POST", path + "/start", "{}")).headers.get("X-Idempotent-Replay"),
    ).toBe("true");

    const move = await patch(token, path, { planned_on: "2026-12-03" });

    expect(move.status).toBe(409);
    expect(reasonOf(ConflictReasonSchema.parse(await move.json()))).toBe("started");
    expect(
      (
        await patch(token, path, {
          exercises: [{ exercise_id: GLOBAL_EXERCISE_ID, sets: [{ reps: 5 }] }],
        })
      ).status,
    ).toBe(409);
    expect((await sendAt(NOW, token, "DELETE", path)).status).toBe(409);
  });

  it("releases a cancelled unit for a move", async () => {
    const token = await userToken("pe-cancel");
    const plan = await planAt(token, "2026-12-02");
    const path = "/api/plans/" + plan.id;

    await sendAt(NOW, token, "POST", path + "/start", "{}");

    const cancelled = PlanSchema.parse(
      await (await sendAt(NOW, token, "POST", path + "/cancel", "{}")).json(),
    );

    expect(cancelled.started_at).toBeNull();
    expect(cancelled.cancelled_at).not.toBeNull();
    expect((await patch(token, path, { planned_on: "2026-12-03" })).status).toBe(200);
  });
});

describe("plan revisions and exercise edits", () => {
  it("refuses a stale expected_updated_at and keeps the stored plan", async () => {
    const token = await userToken("pe-stale");
    const plan = await planAt(token, "2026-12-02");

    const response = await patch(token, "/api/plans/" + plan.id, {
      expected_updated_at: "2000-01-01T00:00:00.000Z",
      title: "Neu",
    });

    expect(response.status).toBe(409);
    expect(reasonOf(ConflictReasonSchema.parse(await response.json()))).toBe("stale");

    const read = PlanSchema.parse(
      await (await sendAt(NOW, token, "GET", "/api/plans/" + plan.id)).json(),
    );

    expect(read.title).toBe(plan.title);
  });

  it("replaces exercises against the revision and marks the plan edited", async () => {
    const token = await userToken("pe-exercises");
    const template = await createTemplate(token, { weekdays: [3] });
    const [plan] = await plansOf(token);

    expect(plan?.origin).toMatchObject({ kind: "routine", template_id: template.id });

    const response = await patch(token, "/api/plans/" + String(plan?.id), {
      expected_updated_at: plan?.updated_at,
      exercises: [
        {
          exercise_id: GLOBAL_EXERCISE_ID,
          sets: [
            { reps: 12, weight_kg: 30, rest_seconds: 60 },
            { reps: 10, weight_kg: 30 },
          ],
        },
      ],
    });

    const edited = PlanSchema.parse(await response.json());

    expect(response.status).toBe(200);
    expect(edited.edited_at).not.toBeNull();
    expect(edited.exercises[0]?.sets.map((set) => set.reps)).toEqual([12, 10]);
    expect(edited.origin).toMatchObject({ origin_on: "2026-12-02", moved: false });
  });
});

describe("one-off moves", () => {
  it("moves one unit, keeps the origin, and the generator does not duplicate it", async () => {
    const token = await userToken("pe-move");
    await createTemplate(token, { weekdays: [3] });

    const [plan] = await plansOf(token);

    const moved = await patch(token, "/api/plans/" + String(plan?.id), {
      planned_on: "2026-12-03",
    });

    const read = PlanSchema.parse(await moved.json());

    expect(moved.status).toBe(200);
    expect(read.planned_on).toBe("2026-12-03");
    expect(read.origin).toMatchObject({ origin_on: "2026-12-02", moved: true });

    await runCron(NOW);
    await runCron(NOW);

    expect(datesOf(await plansOf(token))).toEqual(["2026-12-03"]);
  });

  it("refuses another week and a same-series target, allows an independent unit", async () => {
    const token = await userToken("pe-move-rules");
    await createTemplate(token, { weekdays: [3, 5] });

    const plans = await plansOf(token);
    const wednesday = planOn(plans, "2026-12-02");
    const friday = planOn(plans, "2026-12-04");
    const path = "/api/plans/" + String(wednesday?.id);

    expect((await patch(token, path, { planned_on: "2026-12-09" })).status).toBe(400);

    const occupied = await patch(token, path, { planned_on: String(friday?.planned_on) });

    expect(occupied.status).toBe(409);
    expect(reasonOf(ConflictReasonSchema.parse(await occupied.json()))).toBe("target_occupied");

    const second = await createTemplate(token, { weekdays: [4], title: "Andere" });
    const other = planOn(await plansOf(token), "2026-12-03");

    expect(other?.origin).toMatchObject({ template_id: second.id });
    expect((await patch(token, path, { planned_on: "2026-12-03" })).status).toBe(200);
  });
});

describe("plan editing ownership and detection", () => {
  it("answers 404 to another account and exposes the capability probe", async () => {
    const owner = await userToken("pe-owner");
    const stranger = await userToken("pe-stranger");
    const plan = await planAt(owner, "2026-12-02");
    const path = "/api/plans/" + plan.id;

    expect((await sendAt(NOW, stranger, "POST", path + "/start", "{}")).status).toBe(404);
    expect((await sendAt(NOW, stranger, "POST", path + "/cancel", "{}")).status).toBe(404);
    expect((await patch(stranger, path, { title: "x" })).status).toBe(404);

    const probe = await send(owner, "GET", "/api/plan-editing");

    expect(probe.status).toBe(200);
    expect(await probe.json()).toMatchObject({ plan_editing: { version: 1, week_scope: true } });
  });

  it("marks a plan by its origin after a template change", async () => {
    const token = await userToken("pe-origin");
    const template = await createTemplate(token, { weekdays: [3] });
    const [plan] = await plansOf(token);

    expect(plan?.origin).toEqual({
      kind: "routine",
      template_id: template.id,
      origin_on: "2026-12-02",
      origin_weekday: 3,
      moved: false,
    });
    expect(planById(await plansOf(token), plan?.id)?.planned_on).toBe("2026-12-02");
  });
});

describe("queued cancel", () => {
  it("clears only the start lock it saw and is idempotent when already clear", async () => {
    const token = await userToken("pe-cancel-expected");
    const plan = await planAt(token, "2026-12-02");
    const path = "/api/plans/" + plan.id;

    const first = PlanSchema.parse(
      await (await sendAt(NOW, token, "POST", path + "/start", "{}")).json(),
    );

    const expected = first.started_at;

    await sendAt(NOW, token, "POST", path + "/cancel", "{}");

    const second = PlanSchema.parse(
      await (await sendAt(NOW + 1000, token, "POST", path + "/start", "{}")).json(),
    );

    expect(second.started_at).not.toBe(expected);

    const stale = await sendAt(
      NOW + 1000,
      token,
      "POST",
      path + "/cancel",
      JSON.stringify({ expected_started_at: expected }),
    );

    expect(stale.status).toBe(409);
    expect(reasonOf(ConflictReasonSchema.parse(await stale.json()))).toBe("stale");

    const cancel = (at: number) =>
      sendAt(
        at,
        token,
        "POST",
        path + "/cancel",
        JSON.stringify({ expected_started_at: second.started_at }),
      );

    expect((await cancel(NOW + 1000)).status).toBe(200);
    expect((await cancel(NOW + 1000)).headers.get("X-Idempotent-Replay")).toBe("true");

    await sendAt(NOW + 2000, token, "POST", path + "/start", "{}");

    expect((await sendAt(NOW + 2000, token, "POST", path + "/cancel")).status).toBe(200);
  });
});
