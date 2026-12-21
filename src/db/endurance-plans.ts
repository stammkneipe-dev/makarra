import { z } from "zod";
import type {
  EndurancePlan,
  EndurancePlanExport,
  EndurancePlanMetadata,
  EndurancePlanRow,
  EndurancePlanWrite,
} from "../endurance-plan-schemas";
import { endurancePlanRowSchema, SUPPORTED_RECIPE_VERSION } from "../endurance-plan-schemas";
import type { EnduranceRecipe } from "../endurance-recipe-schemas";
import { enduranceRecipeSchema } from "../endurance-recipe-schemas";

export const PLAN_COLUMNS =
  "id, planned_on, title, notes, recipe_version, recipe, revision, created_at, updated_at";

export const ENDURANCE_PLAN_SELECT = "SELECT " + PLAN_COLUMNS + " FROM endurance_plans";

const guardRowSchema = z.object({ revision: z.number(), recipe_version: z.number() });

/** A stored draft, or the recipe version this Worker does not know. */
export type EndurancePlanRead =
  | Readonly<{ ok: true; plan: EndurancePlan }>
  | Readonly<{ ok: false; id: string; version: number }>;

function metadataOf(row: Readonly<EndurancePlanRow>): EndurancePlanMetadata {
  return {
    id: row.id,
    planned_on: row.planned_on,
    title: row.title,
    notes: row.notes,
    recipe_version: row.recipe_version,
    revision: row.revision,
    created_at: row.created_at,
    updated_at: row.updated_at,
  };
}

function planOf(row: Readonly<EndurancePlanRow>, recipe: Readonly<EnduranceRecipe>): EndurancePlan {
  return { ...metadataOf(row), discipline: recipe.discipline, recipe };
}

/** The read boundary: an unknown stored recipe version is a 409 for the route, never a crash. */
export function readStored(row: Readonly<EndurancePlanRow>): EndurancePlanRead {
  if (row.recipe_version !== SUPPORTED_RECIPE_VERSION) {
    return { ok: false, id: row.id, version: row.recipe_version };
  }

  return { ok: true, plan: planOf(row, enduranceRecipeSchema.parse(JSON.parse(row.recipe))) };
}

/** A row this module just wrote, so its recipe version is the one it stored. */
export function written(row: Readonly<EndurancePlanRow>): EndurancePlan {
  return planOf(row, enduranceRecipeSchema.parse(JSON.parse(row.recipe)));
}

export type NewEndurancePlan = Readonly<{
  id: string;
  userId: string;
  /** The trainer who assigned the draft; null for the athlete's own draft (T2). */
  authorId: string | null;
  clientRequestId: string | null;
  write: EndurancePlanWrite;
  nowIso: string;
}>;

/**
 * Inserts revision 1 and returns the stored draft. Undefined means another request of the same
 * account already used the client_request_id; the route then compares content and answers replay
 * or 409.
 */
export async function insertEndurancePlan(
  db: Readonly<D1Database>,
  plan: Readonly<NewEndurancePlan>,
): Promise<EndurancePlan | undefined> {
  const result = await db
    .prepare(
      "INSERT INTO endurance_plans (id, user_id, author_user_id, client_request_id, planned_on," +
        " title, notes, discipline, recipe_version, recipe, revision, created_at, updated_at)" +
        " VALUES (?1, ?2, ?11, ?3, ?4, ?5, ?6, ?7, ?8, ?9, 1, ?10, ?10)" +
        " ON CONFLICT (user_id, client_request_id) DO NOTHING RETURNING " +
        PLAN_COLUMNS,
    )
    .bind(
      plan.id,
      plan.userId,
      plan.clientRequestId,
      plan.write.planned_on,
      plan.write.title,
      plan.write.notes,
      plan.write.recipe.discipline,
      plan.write.recipe.version,
      JSON.stringify(plan.write.recipe),
      plan.nowIso,
      plan.authorId,
    )
    .all();

  const [raw] = result.results;

  return raw === undefined ? undefined : written(endurancePlanRowSchema.parse(raw));
}

export async function findEndurancePlan(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<EndurancePlanRead | undefined> {
  const raw = await db
    .prepare(ENDURANCE_PLAN_SELECT + " WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .first();

  return raw === null ? undefined : readStored(endurancePlanRowSchema.parse(raw));
}

export async function findEndurancePlanByRequest(
  db: Readonly<D1Database>,
  userId: string,
  clientRequestId: string,
): Promise<EndurancePlanRead | undefined> {
  const raw = await db
    .prepare(ENDURANCE_PLAN_SELECT + " WHERE user_id = ?1 AND client_request_id = ?2")
    .bind(userId, clientRequestId)
    .first();

  return raw === null ? undefined : readStored(endurancePlanRowSchema.parse(raw));
}

/**
 * The user's drafts in the day range. A draft whose stored recipe version this Worker does not know
 * is left out instead of failing the whole list; GET by id still answers 409 for it.
 */
export async function listEndurancePlans(
  db: Readonly<D1Database>,
  userId: string,
  from: string | null,
  to: string | null,
): Promise<EndurancePlan[]> {
  const result = await db
    .prepare(
      ENDURANCE_PLAN_SELECT +
        " WHERE user_id = ?1 AND (?2 IS NULL OR planned_on >= ?2) AND (?3 IS NULL OR planned_on <= ?3)" +
        " ORDER BY planned_on, created_at, id",
    )
    .bind(userId, from, to)
    .all();

  const plans: EndurancePlan[] = [];

  for (const raw of result.results) {
    const read = readStored(endurancePlanRowSchema.parse(raw));

    if (read.ok) plans.push(read.plan);
  }

  return plans;
}

export type EndurancePlanChange = Readonly<{
  id: string;
  userId: string;
  revision: number;
  write: EndurancePlanWrite;
  nowIso: string;
}>;

/**
 * Full replacement guarded by id, owner, revision and the known recipe version in one statement.
 * Undefined means no row matched; the route asks endurancePlanGuard why.
 */
export async function updateEndurancePlan(
  db: Readonly<D1Database>,
  change: Readonly<EndurancePlanChange>,
): Promise<EndurancePlan | undefined> {
  const result = await db
    .prepare(
      "UPDATE endurance_plans SET planned_on = ?3, title = ?4, notes = ?5, discipline = ?6," +
        " recipe_version = ?7, recipe = ?8, revision = revision + 1, updated_at = ?9" +
        " WHERE id = ?1 AND user_id = ?2 AND revision = ?10 AND recipe_version = ?11 RETURNING " +
        PLAN_COLUMNS,
    )
    .bind(
      change.id,
      change.userId,
      change.write.planned_on,
      change.write.title,
      change.write.notes,
      change.write.recipe.discipline,
      change.write.recipe.version,
      JSON.stringify(change.write.recipe),
      change.nowIso,
      change.revision,
      SUPPORTED_RECIPE_VERSION,
    )
    .all();

  const [raw] = result.results;

  return raw === undefined ? undefined : written(endurancePlanRowSchema.parse(raw));
}

/**
 * Deletes only when owner, revision and the known recipe version still match; false is 404 or 409
 * for the route.
 */
export async function deleteEndurancePlan(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  revision: number,
): Promise<boolean> {
  const result = await db
    .prepare(
      "DELETE FROM endurance_plans WHERE id = ?1 AND user_id = ?2 AND revision = ?3" +
        " AND recipe_version = ?4 RETURNING id",
    )
    .bind(id, userId, revision, SUPPORTED_RECIPE_VERSION)
    .all();

  return result.results.length > 0;
}

/**
 * Why a guarded write or delete matched no row, for the user's own draft only: a foreign or
 * missing id is missing, an unknown stored recipe version stays unsupported, else it is stale.
 */
export type EndurancePlanGuard =
  | Readonly<{ kind: "missing" }>
  | Readonly<{ kind: "stale"; revision: number }>
  | Readonly<{ kind: "unsupported"; version: number }>;

export async function endurancePlanGuard(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<EndurancePlanGuard> {
  const raw = await db
    .prepare("SELECT revision, recipe_version FROM endurance_plans WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .first();

  if (raw === null) return { kind: "missing" };

  const row = guardRowSchema.parse(raw);

  return row.recipe_version === SUPPORTED_RECIPE_VERSION
    ? { kind: "stale", revision: row.revision }
    : { kind: "unsupported", version: row.recipe_version };
}

/**
 * Every own draft for the account export. A known recipe version is parsed; an unknown one keeps
 * the exact stored JSON, so the export is lossless and never reads it as version 1.
 */
export async function listEndurancePlansForExport(
  db: Readonly<D1Database>,
  userId: string,
): Promise<EndurancePlanExport[]> {
  const result = await db
    .prepare(ENDURANCE_PLAN_SELECT + " WHERE user_id = ?1 ORDER BY planned_on, created_at, id")
    .bind(userId)
    .all();

  const entries: EndurancePlanExport[] = [];

  for (const raw of result.results) entries.push(exportOf(endurancePlanRowSchema.parse(raw)));

  return entries;
}

function exportOf(row: Readonly<EndurancePlanRow>): EndurancePlanExport {
  const metadata = metadataOf(row);

  if (row.recipe_version === SUPPORTED_RECIPE_VERSION) {
    const parsed = enduranceRecipeSchema.safeParse(JSON.parse(row.recipe));

    if (parsed.success) return { ...metadata, supported: true, recipe: parsed.data };
  }

  return { ...metadata, supported: false, recipe_json: row.recipe };
}
