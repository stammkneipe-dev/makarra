import { env } from "cloudflare:workers";
import { expect, it } from "vitest";
import { z } from "zod";
import {
  draftBody,
  EndurancePlanListSchema,
  EndurancePlanSchema,
  expectedSummary,
  SummarySchema,
  updateBody,
} from "./endurance-flow";
import {
  block,
  meters,
  pace100m,
  runIntervals,
  runIntervalsWithFrame,
  swimRecipe,
  workStep,
} from "./endurance-recipes";
import { setGateDown } from "./gate-flow";
import { browser, linked, person } from "./trainer-plan-editor-flow";
import { send } from "./training-flow";

const Conflict = z.object({
  error: z.object({
    code: z.string(),
    details: z.object({ id: z.string().optional(), reason: z.string().optional() }).optional(),
  }),
});

function root(owner: string): string {
  return "/api/users/" + owner + "/endurance-plans";
}

async function createAssigned(
  trainerToken: string,
  athleteId: string,
  json = draftBody(runIntervals, "2026-12-21"),
) {
  const response = await send(trainerToken, "POST", root(athleteId), json);

  expect(response.status).toBe(201);

  return EndurancePlanSchema.parse(await response.json());
}

/** One linked trainer/athlete pair with one draft the trainer assigned. */
async function assigned(prefix: string) {
  const { trainer, athlete, detail } = await linked(prefix);
  const plan = await createAssigned(trainer.token, athlete.userId);

  return { trainer, athlete, detail, plan, item: root(athlete.userId) + "/" + plan.id };
}

/** A pair whose share request is still pending, plus the accept path. */
async function pending(prefix: string) {
  const trainer = await person(prefix + "-trainer");
  const athlete = await person(prefix + "-athlete");

  const request = await browser(
    trainer.cookie,
    "/api/shares/requests",
    "POST",
    JSON.stringify({ resources: ["plans"] }),
  );

  expect(request.status).toBe(201);

  const link = z.object({ url: z.string() }).parse(await request.json());
  const code = new URL(link.url).searchParams.get("code");

  expect(code).not.toBeNull();

  return {
    trainer,
    athlete,
    detail: "/trainer/" + athlete.userId,
    path: "/api/shares/requests/" + String(code),
  };
}

async function linkTo(
  trainer: Readonly<{ cookie: string }>,
  athlete: Readonly<{ cookie: string }>,
) {
  const response = await browser(
    trainer.cookie,
    "/api/shares/requests",
    "POST",
    JSON.stringify({ resources: ["plans"] }),
  );

  expect(response.status).toBe(201);

  const link = z.object({ url: z.string() }).parse(await response.json());
  const code = new URL(link.url).searchParams.get("code") ?? "";

  const accepted = await browser(
    athlete.cookie,
    "/api/shares/requests/" + code + "/accept",
    "POST",
    JSON.stringify({ resources: ["plans"] }),
  );

  expect(accepted.status).toBe(204);
}

it("answers 404 for trainer endurance calls without the plans grant", async () => {
  const { trainer, athlete, detail } = await pending("endurance-grant");

  expect((await send(trainer.token, "GET", root(athlete.userId))).status).toBe(404);
  expect(
    (await send(trainer.token, "POST", root(athlete.userId), draftBody(runIntervals))).status,
  ).toBe(404);
  expect(
    (await browser(trainer.cookie, detail + "/endurance-plans", "POST", draftBody(runIntervals)))
      .status,
  ).toBe(404);
});

it("answers 200 for the trainer once the athlete accepted the plans grant", async () => {
  const { trainer, athlete, path } = await pending("endurance-accepted");

  const accepted = await browser(
    athlete.cookie,
    path + "/accept",
    "POST",
    JSON.stringify({ resources: ["plans"] }),
  );

  expect(accepted.status).toBe(204);
  expect((await send(trainer.token, "GET", root(athlete.userId))).status).toBe(200);
});

it("renders the endurance sheet and the assigned drafts on the trainer page", async () => {
  const { trainer, detail } = await linked("endurance-page");

  await browser(
    trainer.cookie,
    detail + "/endurance-plans",
    "POST",
    draftBody(runIntervals, "2026-12-21", "Seiten-Test"),
  );

  const html = await (await browser(trainer.cookie, detail)).text();

  expect(html).toContain('name="discipline"');
  expect(html).toContain("endurance-form");
  expect(html).toContain("Seiten-Test");
});

it("answers 503 while the identity gate is down", async () => {
  const { trainer, athlete } = await linked("endurance-gate");

  await setGateDown(athlete.userId, true);

  try {
    expect((await send(trainer.token, "GET", root(athlete.userId))).status).toBe(503);
    expect(
      (await send(trainer.token, "POST", root(athlete.userId), draftBody(runIntervals))).status,
    ).toBe(503);
  } finally {
    await setGateDown(athlete.userId, false);
  }
});

it("keeps the athlete's own drafts out of the trainer's list", async () => {
  const { trainer, athlete } = await linked("endurance-mixed");
  const own = await send(athlete.token, "POST", "/api/endurance-plans", draftBody(runIntervals));

  expect(own.status).toBe(201);

  const assignedPlan = await createAssigned(trainer.token, athlete.userId);
  const list = await send(trainer.token, "GET", root(athlete.userId));

  expect(
    EndurancePlanListSchema.parse(await list.json()).endurance_plans.map((plan) => plan.id),
  ).toEqual([assignedPlan.id]);
  expect(
    (await send(trainer.token, "GET", root(athlete.userId) + "/" + assignedPlan.id)).status,
  ).toBe(200);
});

it("assigns to the athlete, who reads it through the owner route", async () => {
  const { trainer, athlete } = await linked("endurance-assign");
  const assignedPlan = await createAssigned(trainer.token, athlete.userId);

  expect(assignedPlan.summary).toEqual(expectedSummary(runIntervals));

  const own = EndurancePlanListSchema.parse(
    await (await send(athlete.token, "GET", "/api/endurance-plans")).json(),
  );

  expect(own.endurance_plans.map((plan) => plan.id)).toEqual([assignedPlan.id]);
});

it("replaces only at the revision the trainer read", async () => {
  const { trainer, item } = await assigned("endurance-rev");
  const replaced = await send(trainer.token, "PUT", item, updateBody(runIntervalsWithFrame, 1));

  expect(replaced.status).toBe(200);
  expect(EndurancePlanSchema.parse(await replaced.json()).revision).toBe(2);
});

it("refuses a stale replace with 409", async () => {
  const { trainer, item } = await assigned("endurance-stale");

  await send(trainer.token, "PUT", item, updateBody(runIntervalsWithFrame, 1));

  const stale = await send(trainer.token, "PUT", item, updateBody(runIntervals, 1));

  expect(stale.status).toBe(409);
  expect(Conflict.parse(await stale.json()).error.details?.reason).toBe("stale");
});

it("deletes only at the revision the trainer read", async () => {
  const { trainer, item } = await assigned("endurance-delete");

  expect((await send(trainer.token, "DELETE", item + "?revision=2")).status).toBe(409);
  expect((await send(trainer.token, "DELETE", item + "?revision=1")).status).toBe(200);
  expect((await send(trainer.token, "GET", item)).status).toBe(404);
});

it("locks a started draft for its trainer", async () => {
  const { trainer, athlete, plan, item } = await assigned("endurance-started");

  const started = env.DB.prepare(
    "UPDATE endurance_plans SET started_at = '2026-12-21T08:00:00Z' WHERE id = ?1",
  ).bind(plan.id);

  await started.run();

  const edited = await send(trainer.token, "PUT", item, updateBody(runIntervals, 1));

  expect(edited.status).toBe(409);
  expect(Conflict.parse(await edited.json()).error.details?.reason).toBe("started");
  expect((await send(trainer.token, "DELETE", item + "?revision=1")).status).toBe(409);

  const list = EndurancePlanListSchema.parse(
    await (await send(trainer.token, "GET", root(athlete.userId))).json(),
  );

  expect(list.endurance_plans.map((entry) => entry.id)).not.toContain(plan.id);
});

it("hides another trainer's assignment behind 404", async () => {
  const first = await linked("endurance-author-a");
  const second = await linked("endurance-author-b");
  const plan = await createAssigned(first.trainer.token, first.athlete.userId);
  const item = root(first.athlete.userId) + "/" + plan.id;

  await linkTo(second.trainer, first.athlete);

  expect((await send(second.trainer.token, "GET", item)).status).toBe(404);
  expect((await send(second.trainer.token, "PUT", item, updateBody(runIntervals, 1))).status).toBe(
    404,
  );
  expect((await send(second.trainer.token, "DELETE", item + "?revision=1")).status).toBe(404);
  expect((await send(second.trainer.token, "GET", root(first.athlete.userId))).status).toBe(200);
});

it("saves a draft through the trainer web session route", async () => {
  const { trainer, detail } = await linked("endurance-web");

  const saved = await browser(
    trainer.cookie,
    detail + "/endurance-plans",
    "POST",
    draftBody(runIntervals),
  );

  expect(saved.status).toBe(201);

  const reply = z
    .object({ ok: z.literal(true), plan: EndurancePlanSchema })
    .parse(await saved.json());

  expect(reply.plan.summary).toEqual(expectedSummary(runIntervals));
  // The editor sends no pool length for run or bike; the server keeps it for swim.
  expect(reply.plan.recipe.pool_length_m).toBeUndefined();

  const swim = swimRecipe([block([workStep(meters(100), { target: pace100m(120) })])]);
  const swimSaved = await browser(
    trainer.cookie,
    detail + "/endurance-plans",
    "POST",
    draftBody(swim, "2026-12-21", "Becken"),
  );
  const swimReply = z
    .object({ ok: z.literal(true), plan: EndurancePlanSchema })
    .parse(await swimSaved.json());

  expect(swimReply.plan.recipe.pool_length_m).toBe(25);
});

it("previews the T1 totals without saving", async () => {
  const { trainer, detail } = await linked("endurance-preview");

  const preview = await browser(
    trainer.cookie,
    detail + "/endurance-plans/preview",
    "POST",
    JSON.stringify(runIntervalsWithFrame),
  );

  expect(preview.status).toBe(200);
  expect(
    z.object({ ok: z.literal(true), summary: SummarySchema }).parse(await preview.json()).summary,
  ).toEqual(expectedSummary(runIntervalsWithFrame));
});

it("rejects a recipe the T1 schema refuses", async () => {
  const { trainer, athlete, detail } = await linked("endurance-web-invalid");
  const bad = JSON.stringify({ ...runIntervals, discipline: "bike" });
  const preview = await browser(trainer.cookie, detail + "/endurance-plans/preview", "POST", bad);

  expect(preview.status).toBe(400);
  expect((await send(trainer.token, "POST", root(athlete.userId), bad)).status).toBe(400);
});
