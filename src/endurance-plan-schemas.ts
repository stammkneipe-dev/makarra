import { z } from "zod";
import type { EnduranceRecipe } from "./endurance-recipe-schemas";
import { enduranceRecipeSchema } from "./endurance-recipe-schemas";
import { dateSchema } from "./schemas";
import { notesSchema } from "./set-schemas";

/** The only recipe version this Worker writes and reads (T2). */
export const SUPPORTED_RECIPE_VERSION = 1;

const titleSchema = z.string().trim().min(1).max(120);
const clientRequestIdSchema = z.string().trim().min(1).max(200);

/**
 * POST body. discipline and recipe_version are not fields: they come from the recipe, so a draft
 * cannot describe itself two ways (§11).
 */
export const endurancePlanCreateSchema = z
  .strictObject({
    client_request_id: clientRequestIdSchema.optional(),
    planned_on: dateSchema,
    title: titleSchema,
    notes: notesSchema.optional(),
    recipe: enduranceRecipeSchema,
  })
  .readonly();

export type EndurancePlanCreate = z.infer<typeof endurancePlanCreateSchema>;

/** PUT body: the full replacement, guarded by the revision the client read. */
export const endurancePlanUpdateSchema = z
  .strictObject({
    planned_on: dateSchema,
    title: titleSchema,
    notes: notesSchema.optional(),
    revision: z.number().int().min(1),
    recipe: enduranceRecipeSchema,
  })
  .readonly();

export type EndurancePlanUpdate = z.infer<typeof endurancePlanUpdateSchema>;

export const endurancePlanListQuerySchema = z.object({
  from: dateSchema.optional(),
  to: dateSchema.optional(),
});

export type EndurancePlanListQuery = z.infer<typeof endurancePlanListQuerySchema>;

/** DELETE carries the revision as a query parameter; a missing or zero revision is a 400. */
export const endurancePlanDeleteQuerySchema = z.object({
  revision: z.coerce.number().int().min(1),
});

export const endurancePlanRowSchema = z.object({
  id: z.string(),
  planned_on: z.string(),
  title: z.string(),
  notes: z.string().nullable(),
  recipe_version: z.number(),
  recipe: z.string(),
  revision: z.number(),
  created_at: z.string(),
  updated_at: z.string(),
});

export type EndurancePlanRow = z.infer<typeof endurancePlanRowSchema>;

/** The stored columns every response and export entry carries. */
export type EndurancePlanMetadata = Readonly<{
  id: string;
  planned_on: string;
  title: string;
  notes: string | null;
  recipe_version: number;
  revision: number;
  created_at: string;
  updated_at: string;
}>;

/** One stored draft, recipe parsed back through the T1 schema. */
export type EndurancePlan = EndurancePlanMetadata &
  Readonly<{
    discipline: EnduranceRecipe["discipline"];
    recipe: EnduranceRecipe;
  }>;

/**
 * One draft in the account export. A known recipe version is parsed; an unknown one keeps the
 * exact stored JSON instead of being dropped or read as version 1.
 */
export type EndurancePlanExport = EndurancePlanMetadata &
  (
    | Readonly<{ supported: true; recipe: EnduranceRecipe }>
    | Readonly<{ supported: false; recipe_json: string }>
  );

/** What a write stores, after the boundary parsed it. */
export type EndurancePlanWrite = Readonly<{
  planned_on: string;
  title: string;
  notes: string | null;
  recipe: EnduranceRecipe;
}>;
