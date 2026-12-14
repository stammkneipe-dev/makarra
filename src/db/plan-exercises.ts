export async function exerciseInPlan(
  db: Readonly<D1Database>,
  exerciseId: string,
): Promise<boolean> {
  const raw = await db
    .prepare("SELECT 1 AS used FROM plan_exercises WHERE exercise_id = ?1 LIMIT 1")
    .bind(exerciseId)
    .first();

  return raw !== null;
}
