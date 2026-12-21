import { expect, it } from "vitest";
import { z } from "zod";
import { draftBody, EndurancePlanSchema, expectedSummary, SummarySchema } from "./endurance-flow";
import {
  block,
  meters,
  pace100m,
  runIntervals,
  runIntervalsWithFrame,
  swimRecipe,
  workStep,
} from "./endurance-recipes";
import { browser, linked } from "./trainer-plan-editor-flow";
import { send } from "./training-flow";

function root(owner: string): string {
  return "/api/users/" + owner + "/endurance-plans";
}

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
