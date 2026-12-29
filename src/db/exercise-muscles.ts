import { z } from "zod";
import { musclesFromColumn } from "../muscle-schemas";
import type { Muscle } from "../muscle-types";

/** Primary muscles of global or own exercises. A broken column reads as none. */
export async function exercisePrimaryMuscles(
  db: Readonly<D1Database>,
  userId: string,
  ids: readonly string[],
): Promise<Record<string, readonly Muscle[]>> {
  const unique = [...new Set(ids)];

  if (unique.length === 0) return {};

  const placeholders = unique.map((_, index) => "?" + (index + 1)).join(", ");

  const result = await db
    .prepare(
      "SELECT id, muscles FROM exercises WHERE id IN (" +
        placeholders +
        ") AND (user_id IS NULL OR user_id = ?" +
        (unique.length + 1) +
        ")",
    )
    .bind(...unique, userId)
    .all();

  const muscles: Record<string, readonly Muscle[]> = {};

  for (const raw of result.results) {
    const row = z.object({ id: z.string(), muscles: z.string() }).parse(raw);

    const primary = musclesFromColumn(row.muscles).flatMap((entry) =>
      entry.role === "primary" ? [entry.muscle] : [],
    );

    muscles[row.id] = [...new Set(primary)];
  }

  return muscles;
}
