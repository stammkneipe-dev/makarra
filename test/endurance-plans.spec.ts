import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import { enduranceRecipeSchema } from "../src/endurance-recipe-schemas";
import { appFetch } from "./auth-flow";
import {
  ConflictSchema,
  createDraft,
  draftBody,
  EndurancePlanListSchema,
  EndurancePlanSchema,
  expectedSummary,
  readDraft,
  replayableDraftBody,
  updateBody,
} from "./endurance-flow";
import {
  bikeIntervals,
  block,
  meters,
  pace100m,
  runIntervals,
  runIntervalsWithFrame,
  runRecipe,
  swimRecipe,
  time,
  workStep,
} from "./endurance-recipes";
import { failure, send, userToken } from "./training-flow";

const NOT_FOUND = { status: 404, code: "not_found" };

const ValidationSchema = z.object({
  error: z.object({
    code: z.string(),
    details: z.object({
      issues: z.array(z.object({ path: z.string(), message: z.string() })),
    }),
  }),
});

describe("endurance plan auth", () => {
  it("requires a bearer token for the collection and its items", async () => {
    expect((await appFetch("/api/endurance-plans")).status).toBe(401);
    expect((await appFetch("/api/endurance-plans/some-id")).status).toBe(401);
  });
});

describe("endurance plan reads", () => {
  it("creates a draft with its derived fields, a computed summary and canonical storage", async () => {
    const token = await userToken("endurance-read");
    const created = await createDraft(token, draftBody(runIntervalsWithFrame));

    expect(created.revision).toBe(1);
    expect(created.discipline).toBe("run");
    expect(created.recipe_version).toBe(1);
    expect(created.summary).toEqual(expectedSummary(runIntervalsWithFrame));
    expect(await readDraft(token, created.id)).toEqual(created);

    const stored = z
      .object({ recipe: z.string() })
      .parse(
        await env.DB.prepare("SELECT recipe FROM endurance_plans WHERE id = ?1")
          .bind(created.id)
          .first(),
      ).recipe;

    expect(stored).toBe(JSON.stringify(enduranceRecipeSchema.parse(runIntervalsWithFrame)));
  });

  it("filters the list by planned_on inclusively", async () => {
    const token = await userToken("endurance-range");
    const first = await createDraft(token, draftBody(runIntervals, "2026-12-20"));
    const second = await createDraft(token, draftBody(runIntervals, "2026-12-21"));
    const third = await createDraft(token, draftBody(runIntervals, "2026-12-22"));

    const list = await send(token, "GET", "/api/endurance-plans?from=2026-12-21&to=2026-12-22");

    expect(
      EndurancePlanListSchema.parse(await list.json()).endurance_plans.map((plan) => plan.id),
    ).toEqual([second.id, third.id]);
    expect(first.id).not.toBe(second.id);
    expect((await send(token, "GET", "/api/endurance-plans?from=nope")).status).toBe(400);
  });
});

describe("endurance plan writes", () => {
  it("replaces and deletes only with the current revision", async () => {
    const token = await userToken("endurance-write");
    const created = await createDraft(token, draftBody(runIntervals));
    const path = "/api/endurance-plans/" + created.id;

    const replaced = await send(token, "PUT", path, updateBody(bikeIntervals, 1));

    expect(replaced.status).toBe(200);

    const updated = EndurancePlanSchema.parse(await replaced.json());

    expect(updated.revision).toBe(2);
    expect(updated.discipline).toBe("bike");
    expect(updated.recipe).toEqual(enduranceRecipeSchema.parse(bikeIntervals));
    expect(updated.summary).toEqual(expectedSummary(bikeIntervals));

    const stale = await send(token, "PUT", path, updateBody(runIntervals, 1));

    expect(stale.status).toBe(409);
    expect(ConflictSchema.parse(await stale.json()).error.details).toMatchObject({
      id: created.id,
      reason: "stale",
      revision: 2,
    });

    expect((await send(token, "DELETE", path)).status).toBe(400);

    const staleDelete = await send(token, "DELETE", path + "?revision=1");

    expect(staleDelete.status).toBe(409);
    expect(ConflictSchema.parse(await staleDelete.json()).error.details).toMatchObject({
      revision: 2,
    });

    const deleted = await send(token, "DELETE", path + "?revision=2");

    expect(deleted.status).toBe(200);
    expect(await deleted.json()).toEqual({ deleted: true, id: created.id });
    expect(await failure(token, "GET", path)).toEqual(NOT_FOUND);
  });
});

describe("endurance plan concurrency", () => {
  it("lets exactly one of two replacements with the same revision win", async () => {
    const token = await userToken("endurance-race");
    const created = await createDraft(token, draftBody(runIntervals));
    const path = "/api/endurance-plans/" + created.id;

    const [first, second] = await Promise.all([
      send(token, "PUT", path, updateBody(runIntervals, 1, "2026-12-22", "A")),
      send(token, "PUT", path, updateBody(runIntervals, 1, "2026-12-22", "B")),
    ]);

    expect([first.status, second.status].toSorted((a, b) => a - b)).toEqual([200, 409]);

    const read = await readDraft(token, created.id);

    expect(read.revision).toBe(2);
    expect(["A", "B"]).toContain(read.title);
  });
});

describe("endurance plan ownership", () => {
  it("answers 404 for another user's draft, even with a matching revision", async () => {
    const tokenA = await userToken("endurance-own-a");
    const tokenB = await userToken("endurance-own-b");
    const created = await createDraft(tokenA, draftBody(runIntervals));
    const path = "/api/endurance-plans/" + created.id;

    expect(await failure(tokenB, "GET", path)).toEqual(NOT_FOUND);
    expect(await failure(tokenB, "PUT", path, updateBody(runIntervals, 1))).toEqual(NOT_FOUND);
    expect(await failure(tokenB, "DELETE", path + "?revision=1")).toEqual(NOT_FOUND);
    expect(await failure(tokenB, "DELETE", path + "?revision=99")).toEqual(NOT_FOUND);
    expect((await readDraft(tokenA, created.id)).revision).toBe(1);
  });
});

describe("endurance plan replay", () => {
  it("replays the same create and refuses a reused key with other content", async () => {
    const tokenA = await userToken("endurance-replay-a");
    const tokenB = await userToken("endurance-replay-b");
    const body = replayableDraftBody(runIntervals, "2026-12-21", "draft-request-1");
    const first = await createDraft(tokenA, body);

    const replay = await send(tokenA, "POST", "/api/endurance-plans", body);

    expect(replay.status).toBe(200);
    expect(replay.headers.get("X-Idempotent-Replay")).toBe("true");
    expect(EndurancePlanSchema.parse(await replay.json()).id).toBe(first.id);

    const changed = await send(
      tokenA,
      "POST",
      "/api/endurance-plans",
      replayableDraftBody(bikeIntervals, "2026-12-21", "draft-request-1"),
    );

    expect(changed.status).toBe(409);
    expect(ConflictSchema.parse(await changed.json()).error.details).toMatchObject({
      id: first.id,
      reason: "request_id_reused",
    });

    expect((await createDraft(tokenB, body)).id).not.toBe(first.id);
  });
});

describe("endurance plan validation", () => {
  it("rejects envelope fields the recipe owns and recipes the T1 schema rejects", async () => {
    const token = await userToken("endurance-invalid");

    const withDiscipline = JSON.stringify({
      planned_on: "2026-12-21",
      title: "Doppelt beschrieben",
      discipline: "run",
      recipe: runIntervals,
    });

    expect((await send(token, "POST", "/api/endurance-plans", withDiscipline)).status).toBe(400);

    const unknownInRecipe = JSON.stringify({
      planned_on: "2026-12-21",
      title: "Unbekannt",
      recipe: { ...runIntervals, extra: 1 },
    });

    expect((await send(token, "POST", "/api/endurance-plans", unknownInRecipe)).status).toBe(400);

    const shortPool = JSON.stringify({
      planned_on: "2026-12-21",
      title: "Kein ganzes Becken",
      recipe: swimRecipe([block([workStep(meters(110), { target: pace100m(120) })])]),
    });

    expect((await send(token, "POST", "/api/endurance-plans", shortPool)).status).toBe(400);
  });

  it("rejects a recipe the T1 summarizer cannot resolve", async () => {
    const token = await userToken("endurance-steps");
    const tooMany = runRecipe(Array.from({ length: 11 }, () => block([workStep(time(60))], 30)));
    const body = JSON.stringify({ planned_on: "2026-12-21", title: "Zu viele", recipe: tooMany });
    const response = await send(token, "POST", "/api/endurance-plans", body);

    expect(response.status).toBe(400);
    expect(ValidationSchema.parse(await response.json()).error.details.issues[0]?.path).toBe(
      "recipe",
    );
  });
});
