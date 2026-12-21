import { z } from "zod";
import type {
  EndurancePlan,
  EndurancePlanRow,
  EndurancePlanWrite,
} from "../endurance-plan-schemas";
import { endurancePlanRowSchema, SUPPORTED_RECIPE_VERSION } from "../endurance-plan-schemas";
import type { EnduranceRecipe } from "../endurance-recipe-schemas";
import { enduranceRecipeSchema } from "../endurance-recipe-schemas";

const PLAN_COLUMNS =
  "id, planned_on, title, notes, recipe_version, recipe, revision, created_at, updated_at";

const ENDURANCE_PLAN_SELECT = "SELECT " + PLAN_COLUMNS + " FROM endurance_plans";

const revisionRowSchema = z.object({ revision: z.number() });

/** A stored draft, or the recipe version this Worker does not know. */
export type EndurancePlanRead =
  | Readonly<{ ok: true; plan: EndurancePlan }>
  | Readonly<{ ok: false; id: string; version: number }>;

function planOf(row: Readonly<EndurancePlanRow>, recipe: Readonly<EnduranceRecipe>): EndurancePlan {
  return {
    id: row.id,
    planned_on: row.planned_on,
    title: row.title,
    notes: row.notes,
    discipline: recipe.discipline,
    recipe_version: recipe.version,
    recipe,
    revision: row.revision,
    created_at: row.created_at,
    updated_at: row.updated_at,
  };
}

/** The read boundary: an unknown stored recipe version is a 409 for the route, never a crash. */
function readStored(row: Readonly<EndurancePlanRow>): EndurancePlanRead {
  if (row.recipe_version !== SUPPORTED_RECIPE_VERSION) {
    return { ok: false, id: row.id, version: row.recipe_version };
  }

  return { ok: true, plan: planOf(row, enduranceRecipeSchema.parse(JSON.parse(row.recipe))) };
}

/** A row this module just wrote, so its recipe version is the one it stored. */
function written(row: Readonly<EndurancePlanRow>): EndurancePlan {
  return planOf(row, enduranceRecipeSchema.parse(JSON.parse(row.recipe)));
}

export type NewEndurancePlan = Readonly<{
  id: string;
  userId: string;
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
      "INSERT INTO endurance_plans (id, user_id, client_request_id, planned_on, title, notes," +
        " discipline, recipe_version, recipe, revision, created_at, updated_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, 1, ?10, ?10)" +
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
 * Full replacement guarded by id, owner and revision in one statement. Undefined means no row
 * matched; the route checks whether the draft exists at all to answer 404 or 409.
 */
export async function updateEndurancePlan(
  db: Readonly<D1Database>,
  change: Readonly<EndurancePlanChange>,
): Promise<EndurancePlan | undefined> {
  const result = await db
    .prepare(
      "UPDATE endurance_plans SET planned_on = ?3, title = ?4, notes = ?5, discipline = ?6," +
        " recipe_version = ?7, recipe = ?8, revision = revision + 1, updated_at = ?9" +
        " WHERE id = ?1 AND user_id = ?2 AND revision = ?10 RETURNING " +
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
    )
    .all();

  const [raw] = result.results;

  return raw === undefined ? undefined : written(endurancePlanRowSchema.parse(raw));
}

/** Deletes only when owner and revision still match; false is 404 or 409 for the route. */
export async function deleteEndurancePlan(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  revision: number,
): Promise<boolean> {
  const result = await db
    .prepare(
      "DELETE FROM endurance_plans WHERE id = ?1 AND user_id = ?2 AND revision = ?3 RETURNING id",
    )
    .bind(id, userId, revision)
    .all();

  return result.results.length > 0;
}

/** The current revision of the user's own draft, undefined for a missing or foreign id. */
export async function endurancePlanRevision(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<number | undefined> {
  const raw = await db
    .prepare("SELECT revision FROM endurance_plans WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .first();

  return raw === null ? undefined : revisionRowSchema.parse(raw).revision;
}
