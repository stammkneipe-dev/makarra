import { z } from "zod";
import type { Locale } from "../domain/locale";
import type { ErrorBody, Plan } from "../types";
import { validationError } from "../http";
import { findPlan } from "./plans";

const planEditRowSchema = z.object({
  id: z.string(),
  status: z.enum(["planned", "done", "skipped"]),
  planned_on: z.string(),
  program_run_id: z.string().nullable(),
  origin_on: z.string().nullable(),
  started_at: z.string().nullable(),
  updated_at: z.string(),
});

export type PlanEditRow = z.infer<typeof planEditRowSchema>;

export async function loadPlanEditRow(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<PlanEditRow | undefined> {
  const raw = await db
    .prepare(
      "SELECT id, status, planned_on, program_run_id, origin_on, started_at, updated_at" +
        " FROM plans WHERE id = ?1 AND user_id = ?2",
    )
    .bind(id, userId)
    .first();

  return raw === null ? undefined : planEditRowSchema.parse(raw);
}

export function startStatement(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  nowIso: string,
): D1PreparedStatement {
  return db
    .prepare(
      "UPDATE plans SET started_at = ?3, cancelled_at = NULL, updated_at = ?3" +
        " WHERE id = ?1 AND user_id = ?2 AND status = 'planned' AND started_at IS NULL",
    )
    .bind(id, userId, nowIso);
}

export function cancelStatement(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  nowIso: string,
  expectedStartedAt: string | null | undefined,
): D1PreparedStatement {
  // A queued offline cancel compares the lock it saw: it never clears a newer start.
  return expectedStartedAt === undefined
    ? db
        .prepare(
          "UPDATE plans SET started_at = NULL, cancelled_at = ?3, updated_at = ?3" +
            " WHERE id = ?1 AND user_id = ?2 AND started_at IS NOT NULL",
        )
        .bind(id, userId, nowIso)
    : db
        .prepare(
          "UPDATE plans SET started_at = NULL, cancelled_at = ?3, updated_at = ?3" +
            " WHERE id = ?1 AND user_id = ?2 AND started_at = ?4",
        )
        .bind(id, userId, nowIso, expectedStartedAt);
}

/**
 * The last statements of a guarded batch: a row lands in plan_apply_guards only when the
 * condition still holds, and a failed condition inserts NULL into a NOT NULL column, which rolls
 * the whole D1 batch back. The row is removed again in the same batch.
 */
export function guardStatements(
  db: Readonly<D1Database>,
  revision: string,
  condition: string,
  values: readonly (string | number | null)[],
): D1PreparedStatement[] {
  return [
    db
      .prepare(
        "INSERT INTO plan_apply_guards (revision, ok) SELECT ?1, CASE WHEN (" +
          condition +
          ") THEN 1 ELSE NULL END",
      )
      .bind(revision, ...values),
    db.prepare("DELETE FROM plan_apply_guards WHERE revision = ?1").bind(revision),
  ];
}

export type PlanEditOutcome =
  | { readonly ok: true; readonly plan: Plan; readonly replay: boolean }
  | { readonly ok: false; readonly status: 404 | 409; readonly body: ErrorBody };

export function startedConflict(id: string): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "The unit was started on another device. Reload it.",
      details: { id, reason: "started" },
    },
  };
}

export function staleConflict(id: string): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "The unit changed since you read it. Reload it.",
      details: { id, reason: "stale" },
    },
  };
}

export function notPlannedConflict(id: string): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "Only a planned unit can be changed this way.",
      details: { id, reason: "not_planned" },
    },
  };
}

export function targetOccupied(id: string, targetOn: string): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "Another unit of this plan is already on " + targetOn + ".",
      details: { id, reason: "target_occupied" },
    },
  };
}

export function orderConflict(id: string): ErrorBody {
  return {
    error: {
      code: "conflict",
      message: "Moving this unit would overtake the next session.",
      details: { id, reason: "order" },
    },
  };
}

export function invalidMove(message: string): ErrorBody {
  return validationError(message, [{ path: "planned_on", message }]);
}

/** The plan after a write, or undefined for a vanished row. */
export function readPlan(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
  locale: Locale,
): Promise<Plan | undefined> {
  return findPlan(db, id, userId, locale);
}
