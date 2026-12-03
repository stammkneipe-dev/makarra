import { bodyweightRowSchema } from "../schemas";
import type { TrendPoint } from "../trend-types";
import type { Bodyweight, DateString } from "../types";

const BODYWEIGHT_SELECT = "SELECT id, measured_on, weight_kg, notes, created_at FROM bodyweight";

const trendPointRowSchema = bodyweightRowSchema.omit({ created_at: true });

/** Newest measured_on first. */
export async function listBodyweight(
  db: Readonly<D1Database>,
  userId: string,
  limit: number,
): Promise<Bodyweight[]> {
  const result = await db
    .prepare(BODYWEIGHT_SELECT + " WHERE user_id = ?1 ORDER BY measured_on DESC LIMIT ?2")
    .bind(userId, limit)
    .all();

  const entries: Bodyweight[] = [];

  for (const raw of result.results) entries.push(bodyweightRowSchema.parse(raw));

  return entries;
}

/** Every row of the user, oldest measured_on first. */
export async function allBodyweight(
  db: Readonly<D1Database>,
  userId: string,
): Promise<Bodyweight[]> {
  const result = await db
    .prepare(BODYWEIGHT_SELECT + " WHERE user_id = ?1 ORDER BY measured_on")
    .bind(userId)
    .all();

  const entries: Bodyweight[] = [];

  for (const raw of result.results) entries.push(bodyweightRowSchema.parse(raw));

  return entries;
}

/** Points with from <= measured_on <= to, oldest first, as the trend expects them. */
export async function bodyweightBetween(
  db: Readonly<D1Database>,
  userId: string,
  from: DateString,
  to: DateString,
): Promise<TrendPoint[]> {
  const result = await db
    .prepare(
      "SELECT id, measured_on, weight_kg, notes FROM bodyweight" +
        " WHERE user_id = ?1 AND measured_on BETWEEN ?2 AND ?3 ORDER BY measured_on",
    )
    .bind(userId, from, to)
    .all();

  const points: TrendPoint[] = [];

  for (const raw of result.results) points.push(trendPointRowSchema.parse(raw));

  return points;
}

export async function findBodyweight(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<Bodyweight | undefined> {
  const raw = await db
    .prepare(BODYWEIGHT_SELECT + " WHERE id = ?1 AND user_id = ?2")
    .bind(id, userId)
    .first();

  return raw === null ? undefined : bodyweightRowSchema.parse(raw);
}

export async function findBodyweightOn(
  db: Readonly<D1Database>,
  measuredOn: DateString,
  userId: string,
): Promise<Bodyweight | undefined> {
  const raw = await db
    .prepare(BODYWEIGHT_SELECT + " WHERE measured_on = ?1 AND user_id = ?2")
    .bind(measuredOn, userId)
    .first();

  return raw === null ? undefined : bodyweightRowSchema.parse(raw);
}

/** Returns false when the user already has a row on that date. */
export async function insertBodyweight(
  db: Readonly<D1Database>,
  entry: Readonly<Bodyweight>,
  userId: string,
): Promise<boolean> {
  const result = await db
    .prepare(
      "INSERT INTO bodyweight (id, user_id, measured_on, weight_kg, notes, created_at)" +
        " VALUES (?1, ?2, ?3, ?4, ?5, ?6) ON CONFLICT (user_id, measured_on) DO NOTHING",
    )
    .bind(entry.id, userId, entry.measured_on, entry.weight_kg, entry.notes, entry.created_at)
    .run();

  return result.meta.changes === 1;
}

/** Returns false when the new date is taken by another row of the user. */
export async function updateBodyweight(
  db: Readonly<D1Database>,
  entry: Readonly<Bodyweight>,
  userId: string,
): Promise<boolean> {
  const result = await db
    .prepare(
      "UPDATE OR IGNORE bodyweight SET measured_on = ?3, weight_kg = ?4, notes = ?5" +
        " WHERE id = ?1 AND user_id = ?2",
    )
    .bind(entry.id, userId, entry.measured_on, entry.weight_kg, entry.notes)
    .run();

  return result.meta.changes === 1;
}

export async function deleteBodyweight(
  db: Readonly<D1Database>,
  id: string,
  userId: string,
): Promise<void> {
  await db.prepare("DELETE FROM bodyweight WHERE id = ?1 AND user_id = ?2").bind(id, userId).run();
}
