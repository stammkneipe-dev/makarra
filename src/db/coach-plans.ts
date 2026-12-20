import type { z } from "zod";
import type { coachPatchSchema } from "../plan-schemas";

export async function changeAuthoredPlan(
  db: Readonly<D1Database>,
  owner: string,
  author: string,
  id: string,
  patch: Readonly<z.infer<typeof coachPatchSchema>> | "delete",
) {
  const where =
    " WHERE user_id=?1 AND created_by_user_id=?2 AND id=?3 AND status='planned' AND started_at IS NULL";

  const statement =
    patch === "delete"
      ? db.prepare("DELETE FROM plans" + where).bind(owner, author, id)
      : db
          .prepare(
            "UPDATE plans SET title=coalesce(?4,title),planned_on=coalesce(?5,planned_on),notes=CASE WHEN ?6 THEN ?7 ELSE notes END,updated_at=?8" +
              where,
          )
          .bind(
            owner,
            author,
            id,
            patch.title ?? null,
            patch.planned_on ?? null,
            patch.notes === undefined ? 0 : 1,
            patch.notes ?? null,
            new Date().toISOString(),
          );

  const result = await statement.run();

  // D1 also counts the cascading deletes of exercises and sets.
  return result.meta.changes > 0;
}
