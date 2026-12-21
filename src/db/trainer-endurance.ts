import { z } from "zod";
import type { EndurancePlan } from "../endurance-plan-schemas";
import { endurancePlanRowSchema, SUPPORTED_RECIPE_VERSION } from "../endurance-plan-schemas";
import type { EndurancePlanChange, EndurancePlanRead } from "./endurance-plans";
import { ENDURANCE_PLAN_SELECT, PLAN_COLUMNS, readStored, written } from "./endurance-plans";

// Trainer-authored endurance drafts: reads and guarded writes scoped to the trainer who assigned
// them. The athlete keeps owning the rows; started drafts are locked for their author.

const authoredGuardRowSchema = z.object({
  revision: z.number(),
  recipe_version: z.number(),
  started_at: z.string().nullable(),
});

/** Why a trainer's write to their own assigned draft matched nothing. */
export type AuthoredEnduranceGuard =
  | Readonly<{ kind: "missing" }>
  | Readonly<{ kind: "started" }>
  | Readonly<{ kind: "stale"; revision: number }>
  | Readonly<{ kind: "unsupported"; version: number }>;

/**
 * The trainer's own drafts for one athlete. Another trainer's rows and the athlete's own rows stay
 * out, and an unknown stored recipe version is skipped like the owner list does.
 */
export async function listAuthoredEndurancePlans(
  db: Readonly<D1Database>,
  ownerId: string,
  authorId: string,
  from: string | null,
  to: string | null,
): Promise<EndurancePlan[]> {
  const result = await db
    .prepare(
      ENDURANCE_PLAN_SELECT +
        " WHERE user_id = ?1 AND author_user_id = ?2 AND started_at IS NULL" +
        " AND (?3 IS NULL OR planned_on >= ?3) AND (?4 IS NULL OR planned_on <= ?4)" +
        " ORDER BY planned_on, created_at, id",
    )
    .bind(ownerId, authorId, from, to)
    .all();

  const plans: EndurancePlan[] = [];

  for (const raw of result.results) {
    const read = readStored(endurancePlanRowSchema.parse(raw));

    if (read.ok) plans.push(read.plan);
  }

  return plans;
}

/** A draft only its authoring trainer may read; another trainer's id is missing. */
export async function findAuthoredEndurancePlan(
  db: Readonly<D1Database>,
  id: string,
  ownerId: string,
  authorId: string,
): Promise<EndurancePlanRead | undefined> {
  const raw = await db
    .prepare(ENDURANCE_PLAN_SELECT + " WHERE id = ?1 AND user_id = ?2 AND author_user_id = ?3")
    .bind(id, ownerId, authorId)
    .first();

  return raw === null ? undefined : readStored(endurancePlanRowSchema.parse(raw));
}

/**
 * Why a guarded trainer write matched no row, for a draft the trainer authored. A started draft is
 * a conflict, never editable; a stale revision and an unknown version are conflicts too.
 */
export async function authoredEnduranceGuard(
  db: Readonly<D1Database>,
  id: string,
  ownerId: string,
  authorId: string,
): Promise<AuthoredEnduranceGuard> {
  const raw = await db
    .prepare(
      "SELECT revision, recipe_version, started_at FROM endurance_plans" +
        " WHERE id = ?1 AND user_id = ?2 AND author_user_id = ?3",
    )
    .bind(id, ownerId, authorId)
    .first();

  if (raw === null) return { kind: "missing" };

  const row = authoredGuardRowSchema.parse(raw);

  if (row.started_at !== null) return { kind: "started" };

  return row.recipe_version === SUPPORTED_RECIPE_VERSION
    ? { kind: "stale", revision: row.revision }
    : { kind: "unsupported", version: row.recipe_version };
}

/**
 * Full replacement by the authoring trainer, guarded by owner, author, revision, known version and
 * an unstarted draft in one statement. Undefined means no row matched.
 */
export async function updateAuthoredEndurancePlan(
  db: Readonly<D1Database>,
  change: Readonly<EndurancePlanChange>,
  authorId: string,
): Promise<EndurancePlan | undefined> {
  const result = await db
    .prepare(
      "UPDATE endurance_plans SET planned_on = ?3, title = ?4, notes = ?5, discipline = ?6," +
        " recipe_version = ?7, recipe = ?8, revision = revision + 1, updated_at = ?9" +
        " WHERE id = ?1 AND user_id = ?2 AND revision = ?10 AND recipe_version = ?11" +
        " AND author_user_id = ?12 AND started_at IS NULL RETURNING " +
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
      authorId,
    )
    .all();

  const [raw] = result.results;

  return raw === undefined ? undefined : written(endurancePlanRowSchema.parse(raw));
}

/** Deletes only the trainer's own unstarted draft at the revision they read. */
export async function deleteAuthoredEndurancePlan(
  db: Readonly<D1Database>,
  id: string,
  ownerId: string,
  authorId: string,
  revision: number,
): Promise<boolean> {
  const result = await db
    .prepare(
      "DELETE FROM endurance_plans WHERE id = ?1 AND user_id = ?2 AND author_user_id = ?3" +
        " AND revision = ?4 AND recipe_version = ?5 AND started_at IS NULL RETURNING id",
    )
    .bind(id, ownerId, authorId, revision, SUPPORTED_RECIPE_VERSION)
    .all();

  return result.results.length > 0;
}
