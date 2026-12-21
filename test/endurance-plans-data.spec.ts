import { env } from "cloudflare:workers";
import { describe, expect, it } from "vitest";
import { z } from "zod";
import { enduranceRecipeSchema } from "../src/endurance-recipe-schemas";
import { rowCount, userIdOf } from "./auth-flow";
import {
  ConflictSchema,
  createDraft,
  draftBody,
  EndurancePlanListSchema,
  expectedSummary,
  readDraft,
  updateBody,
} from "./endurance-flow";
import {
  bikeIntervals,
  runIntervals,
  runIntervalsWithFrame,
  swimIntervalsA,
  swimIntervalsB,
} from "./endurance-recipes";
import { planBody, PlanListSchema } from "./plan-flow";
import { ExportSchema } from "./read-flow";
import { failure, send, userToken } from "./training-flow";

const NOT_FOUND = { status: 404, code: "not_found" };

const VERSION_TWO = JSON.stringify({ version: 2, discipline: "run", blocks: [] });

const ExportDraftSchema = z
  .object({
    id: z.string(),
    recipe_version: z.number(),
    supported: z.boolean(),
    recipe: z.json().optional(),
    recipe_json: z.string().optional(),
  })
  .readonly();

async function insertFutureDraft(userId: string, id: string): Promise<void> {
  await env.DB.prepare(
    "INSERT INTO endurance_plans (id, user_id, client_request_id, planned_on, title, notes," +
      " discipline, recipe_version, recipe, revision, created_at, updated_at)" +
      " VALUES (?1, ?2, NULL, '2026-12-21', 'Future', NULL, 'run', 2, ?3, 1," +
      " '2026-12-21T00:00:00.000Z', '2026-12-21T00:00:00.000Z')",
  )
    .bind(id, userId, VERSION_TWO)
    .run();
}

describe("endurance plan storage", () => {
  it("round-trips every T1 example recipe with identical sums", async () => {
    const token = await userToken("endurance-vectors");

    const recipes = [
      runIntervals,
      runIntervalsWithFrame,
      bikeIntervals,
      swimIntervalsA,
      swimIntervalsB,
    ];

    const results = await Promise.all(
      recipes.map(async (recipe) => {
        const created = await createDraft(token, draftBody(recipe));

        return { recipe, created, read: await readDraft(token, created.id) };
      }),
    );

    for (const { recipe, created, read } of results) {
      expect(read.recipe).toEqual(enduranceRecipeSchema.parse(recipe));
      expect(read.summary).toEqual(created.summary);
      expect(read.summary).toEqual(expectedSummary(recipe));
    }
  });

  it("keeps the recipe column JSON-valid", async () => {
    const token = await userToken("endurance-check");
    const created = await createDraft(token, draftBody(runIntervals));

    await expect(
      env.DB.prepare("UPDATE endurance_plans SET recipe = 'not json' WHERE id = ?1")
        .bind(created.id)
        .run(),
    ).rejects.toThrow(/CHECK constraint/u);
  });
});

describe("endurance plan versions", () => {
  it("answers 409 for an unknown stored version and hides it from the list", async () => {
    const subject = "endurance-version";
    const token = await userToken(subject);

    await insertFutureDraft(await userIdOf(subject), "future-draft");

    const read = await send(token, "GET", "/api/endurance-plans/future-draft");

    expect(read.status).toBe(409);
    expect(ConflictSchema.parse(await read.json()).error.details).toMatchObject({
      id: "future-draft",
      reason: "unsupported_recipe_version",
      version: 2,
    });

    const list = await send(token, "GET", "/api/endurance-plans");

    expect(EndurancePlanListSchema.parse(await list.json()).endurance_plans).toEqual([]);
  });
});

describe("endurance plan version guards", () => {
  it("refuses to replace or delete an unknown version and leaves the row untouched", async () => {
    const subject = "endurance-version-guard";
    const token = await userToken(subject);
    const other = await userToken("endurance-version-guard-other");

    await insertFutureDraft(await userIdOf(subject), "future-guarded");

    const path = "/api/endurance-plans/future-guarded";
    const body = updateBody(runIntervals, 1);
    const replaced = await send(token, "PUT", path, body);

    expect(replaced.status).toBe(409);
    expect(ConflictSchema.parse(await replaced.json()).error.details).toMatchObject({
      id: "future-guarded",
      reason: "unsupported_recipe_version",
      version: 2,
    });

    const deleted = await send(token, "DELETE", path + "?revision=1");

    expect(deleted.status).toBe(409);
    expect(ConflictSchema.parse(await deleted.json()).error.details).toMatchObject({
      reason: "unsupported_recipe_version",
      version: 2,
    });

    expect(await failure(other, "PUT", path, body)).toEqual(NOT_FOUND);
    expect(await failure(other, "DELETE", path + "?revision=1")).toEqual(NOT_FOUND);

    const row = z
      .object({ recipe: z.string(), recipe_version: z.number(), revision: z.number() })
      .parse(
        await env.DB.prepare(
          "SELECT recipe, recipe_version, revision FROM endurance_plans WHERE id = 'future-guarded'",
        ).first(),
      );

    expect(row).toEqual({ recipe: VERSION_TWO, recipe_version: 2, revision: 1 });
  });
});

describe("endurance plan export versions", () => {
  it("exports an unknown recipe losslessly instead of dropping or reading it as v1", async () => {
    const subject = "endurance-version-export";
    const token = await userToken(subject);

    await insertFutureDraft(await userIdOf(subject), "future-export");

    const known = await createDraft(token, draftBody(runIntervals));
    const exported = await send(token, "GET", "/api/export");

    const drafts = z
      .object({ endurance_plans: z.array(ExportDraftSchema) })
      .parse(await exported.json()).endurance_plans;

    expect(drafts).toContainEqual({
      id: "future-export",
      recipe_version: 2,
      supported: false,
      recipe_json: VERSION_TWO,
    });
    expect(drafts).toContainEqual(expect.objectContaining({ id: known.id, supported: true }));
  });
});

describe("endurance plan export and deletion", () => {
  it("exports only own drafts and cascades them when the account is deleted", async () => {
    const subject = "endurance-export";
    const token = await userToken(subject);
    const other = await userToken("endurance-export-other");
    const mine = await createDraft(token, draftBody(runIntervals));
    const foreign = await createDraft(other, draftBody(bikeIntervals));

    const exported = await send(token, "GET", "/api/export");

    expect(exported.status).toBe(200);

    const document = ExportSchema.parse(await exported.json());

    expect(document.endurance_plans.map((plan) => plan.id)).toEqual([mine.id]);
    expect(JSON.stringify(document)).not.toContain(foreign.id);

    const userId = await userIdOf(subject);

    const deleted = await send(
      token,
      "DELETE",
      "/api/account",
      JSON.stringify({ email: subject + "@example.com" }),
    );

    expect(deleted.status).toBe(200);
    expect(
      await rowCount("SELECT count(*) AS n FROM endurance_plans WHERE user_id = ?1", userId),
    ).toBe(0);
    expect(
      await rowCount("SELECT count(*) AS n FROM endurance_plans WHERE id = ?1", foreign.id),
    ).toBe(1);
  });
});

describe("endurance plan legacy isolation", () => {
  it("leaves the strength plan world and its list unchanged", async () => {
    const token = await userToken("endurance-legacy");
    const draft = await createDraft(token, draftBody(runIntervals));
    const plan = await send(token, "POST", "/api/plans", planBody("2026-12-21"));

    expect(plan.status).toBe(201);

    const plans = PlanListSchema.parse(await (await send(token, "GET", "/api/plans")).json()).plans;

    const drafts = EndurancePlanListSchema.parse(
      await (await send(token, "GET", "/api/endurance-plans")).json(),
    ).endurance_plans;

    expect(plans.length).toBe(1);
    expect(drafts.map((entry) => entry.id)).toEqual([draft.id]);
  });
});
