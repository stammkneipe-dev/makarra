import { expect } from "vitest";
import { z } from "zod";
import { summarizeEnduranceRecipe } from "../src/domain/endurance-recipe";
import { enduranceRecipeSchema } from "../src/endurance-recipe-schemas";
import type { RecipeFixture } from "./endurance-recipes";
import { send } from "./training-flow";

export const SummarySchema = z.strictObject({
  warmup_s: z.number(),
  work_s: z.number(),
  recovery_s: z.number(),
  cooldown_s: z.number(),
  total_s: z.number(),
  work_m: z.number().nullable(),
  total_m: z.number().nullable(),
});

export const EndurancePlanSchema = z.strictObject({
  id: z.string(),
  planned_on: z.string(),
  title: z.string(),
  notes: z.string().nullable(),
  discipline: z.enum(["run", "bike", "swim"]),
  recipe_version: z.number(),
  recipe: enduranceRecipeSchema,
  revision: z.number(),
  created_at: z.string(),
  updated_at: z.string(),
  summary: SummarySchema.optional(),
});

export type EndurancePlanView = z.infer<typeof EndurancePlanSchema>;

export const EndurancePlanListSchema = z.strictObject({
  endurance_plans: z.array(EndurancePlanSchema),
});

export const ConflictSchema = z.object({
  error: z.object({
    code: z.string(),
    message: z.string(),
    details: z
      .object({
        id: z.string().optional(),
        reason: z.string().optional(),
        revision: z.number().optional(),
        version: z.number().optional(),
      })
      .optional(),
  }),
});

export function draftBody(
  recipe: RecipeFixture,
  plannedOn = "2026-12-21",
  title = "Eigener Ausdauerplan",
): string {
  return JSON.stringify({ planned_on: plannedOn, title, notes: null, recipe });
}

export function replayableDraftBody(
  recipe: RecipeFixture,
  plannedOn: string,
  requestId: string,
): string {
  return JSON.stringify({
    client_request_id: requestId,
    planned_on: plannedOn,
    title: "Eigener Ausdauerplan",
    recipe,
  });
}

export function updateBody(
  recipe: RecipeFixture,
  revision: number,
  plannedOn = "2026-12-22",
  title = "Geändert",
): string {
  return JSON.stringify({ planned_on: plannedOn, title, revision, recipe });
}

export async function createDraft(token: string, json: string): Promise<EndurancePlanView> {
  const response = await send(token, "POST", "/api/endurance-plans", json);

  expect(response.status).toBe(201);

  return EndurancePlanSchema.parse(await response.json());
}

export async function readDraft(token: string, id: string): Promise<EndurancePlanView> {
  const response = await send(token, "GET", "/api/endurance-plans/" + id);

  expect(response.status).toBe(200);

  return EndurancePlanSchema.parse(await response.json());
}

export function expectedSummary(recipe: RecipeFixture): z.infer<typeof SummarySchema> {
  const result = summarizeEnduranceRecipe(enduranceRecipeSchema.parse(recipe));

  if (!result.ok) throw new Error("The fixture must resolve.");

  return result.summary;
}
